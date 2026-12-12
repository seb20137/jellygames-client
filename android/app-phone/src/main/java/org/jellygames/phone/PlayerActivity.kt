package org.jellygames.phone

import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jellygames.phone.ui.Blur
import org.webrtc.EglRenderer
import org.jellygames.core.api.Log
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.Pads
import org.jellygames.core.domain.PlayRequest
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.GamepadBridge
import org.jellygames.core.stream.StreamSettings
import org.jellygames.core.stream.WebRtc
import org.jellygames.phone.touch.Consoles
import org.jellygames.phone.touch.TouchPadView
import org.jellygames.phone.ui.PhoneTheme
import org.jellygames.phone.ui.PlayerUi
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * Lecteur : plein écran immersif en paysage, vidéo H.264 décodée en matériel (SurfaceView), son
 * Opus, écran allumé. Manette Bluetooth et manette tactile ; la manette tactile se masque seule quand
 * une manette est branchée et revient quand elle se déconnecte.
 */
class PlayerActivity : ComponentActivity() {
    lateinit var ctl: PlayerController
    lateinit var renderer: SurfaceViewRenderer
    /** Le cadre plein écran qui centre la vidéo. */
    lateinit var videoFrame: android.widget.FrameLayout
    lateinit var touch: TouchPadView
    val store get() = Phone.store

    /** Une vraie manette est branchée. */
    val padConnected = mutableStateOf(false)
    /** Contrôles tactiles demandés à l'écran (masqués automatiquement si une manette est branchée). */
    val touchWanted = mutableStateOf(true)
    /** L'éditeur de disposition est ouvert (depuis le menu en jeu). */
    val editing = mutableStateOf(false)
    /** Console de la partie : choisit la disposition par défaut. */
    lateinit var console: String
    val gameId get() = ctl.request.gameId

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = refreshPads()
        override fun onInputDeviceChanged(id: Int) = refreshPads()
        override fun onInputDeviceRemoved(id: Int) { ctl.onDeviceRemoved(id); refreshPads() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        val model = AppModel.instance
        ctl = PlayerController(model, PlayRequest.from(intent)) { finish() }
        console = if (ctl.request.setupPath != null) "full" else Consoles.keyOf(ctl.game?.group)

        // qualité de départ : celle du profil, réduite hors Wi-Fi si demandé
        val p = store.current.value
        val q = if (Phone.lowQualityNext) p.mobile else p.wifi
        Phone.lowQualityNext = false
        ctl.settingsOverride = StreamSettings(q.resolution, q.fps, q.bitrate, false)
        model.prefs.setResolution(q.resolution); model.prefs.setFps(q.fps); model.prefs.setBitrate(q.bitrate)
        Log.info("Téléphone : départ en ${q.resolution} ${q.fps} i/s, débit ${if (q.bitrate == 0) "auto" else q.bitrate}")

        renderer = SurfaceViewRenderer(this).apply {
            init(WebRtc.egl.eglBaseContext, object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() { runOnUiThread { ctl.session.value?.onFirstFrame() } }
                override fun onFrameResolutionChanged(w: Int, h: Int, rotation: Int) {}
            })
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
        }
        // La vue vidéo prend la forme de la vidéo (16:9), centrée, bandes noires autour : remplie
        // de force, elle rognerait l'image pour coller à l'écran du téléphone (20:9…), car le rendu
        // WebRTC recadre l'image à la forme de la vue.
        videoFrame = android.widget.FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(renderer, android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
            // contrôles tactiles masqués : toucher l'image ouvre le menu
            setOnClickListener { if (!touchVisibleNow()) ctl.toggleMenu() }
        }
        touch = TouchPadView(this).apply {
            layout = store.layoutFor(console, gameId)
            padType = p.padType
            haptics = p.haptics
            onState = { b, a -> ctl.session.value?.gamepads?.handleVirtual(b, a) }
            onMenu = { ctl.toggleMenu() }
        }
        setContent {
            PhoneTheme {
                BackHandler { onBack() }
                PlayerUi(this)
            }
        }
        hideSystemUi()
        lifecycleScope.launch { ctl.session.collect { it?.setSink(renderer) } }
        // tout ce qui cache la manette tactile relâche ses boutons
        lifecycleScope.launch {
            combine(ctl.menuOpen, ctl.overlay, ctl.loadingVisible) { m, o, l -> m || o || l }.collect { hidden ->
                if (hidden) touch.releaseAll()
            }
        }
        // capture réduite et floutée de la vidéo tant qu'un panneau en verre est affiché (menu, erreur)
        lifecycleScope.launch {
            combine(ctl.menuOpen, ctl.overlay) { m, o -> m || o }.collect { open ->
                if (!open) return@collect
                while (isActive && (ctl.menuOpen.value || ctl.overlay.value)) {
                    grabFrame()
                    delay(300)
                }
            }
        }
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, null)
        refreshPads()
        ctl.start()
        // pas de manette branchée : la manette du profil, sans poser la question
        if (ctl.phase.value == PlayerController.Phase.CHOOSE_PAD && Pads.connected().isEmpty()) {
            val i = ctl.padOptions.indexOfFirst { it.type == p.padType }.coerceAtLeast(0)
            ctl.chooseByTouch(i)
        }
    }

    /** Page du menu à ouvrir (ex. « salon » depuis le panneau de chat). */
    val menuPage = mutableStateOf<String?>(null)

    /** Image réduite et floutée de la vidéo, pour le verre du menu. */
    val snapshot = mutableStateOf<Bitmap?>(null)

    private fun grabFrame() {
        if (ctl.loadingVisible.value) return
        renderer.addFrameListener(EglRenderer.FrameListener { bmp ->
            val blurred = Blur.box(bmp, 3, 2)
            runOnUiThread { if (!isDestroyed) snapshot.value = blurred }
        }, 0.1f)
    }

    /** La manette tactile est à l'écran en ce moment. */
    fun touchVisibleNow(): Boolean = touchWanted.value && !editing.value

    private fun refreshPads() {
        val connected = Pads.connected().isNotEmpty()
        if (connected == padConnected.value) return
        padConnected.value = connected
        val auto = store.current.value.autoHide
        if (connected) {
            Log.info("Manette branchée : contrôles tactiles ${if (auto) "masqués" else "gardés"}")
            if (auto) hideTouch()
        } else {
            Log.info("Plus de manette : contrôles tactiles affichés")
            touchWanted.value = true
        }
    }

    fun hideTouch() {
        touchWanted.value = false
        touch.releaseAll()
        ctl.session.value?.gamepads?.releaseVirtual()
    }

    fun showTouch() { touchWanted.value = true }

    /** La disposition a été enregistrée dans l'éditeur. */
    fun reloadLayout() {
        val p = store.current.value
        touch.layout = store.layoutFor(console, gameId)
        touch.haptics = p.haptics
        touch.padType = p.padType
    }

    private fun hideSystemUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Retour : pages du menu gérées par l'interface ; ici le reste. */
    var menuBack: (() -> Boolean)? = null

    fun onBack() {
        val s = ctl.session.value
        when {
            editing.value -> editing.value = false
            ctl.phase.value != PlayerController.Phase.LAUNCH -> ctl.abandonChoice()
            s == null -> if (ctl.launchError.value != null) ctl.leave(false) else ctl.cancel()
            ctl.loadingVisible.value && !ctl.menuOpen.value -> ctl.cancel()
            ctl.menuOpen.value -> if (menuBack?.invoke() != true) ctl.closeMenu()
            ctl.overlay.value -> ctl.leave(false)
            else -> ctl.toggleMenu()          // en jeu : le geste Retour ouvre le menu
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // les touches du téléphone (Retour, volume, clavier à l'écran) restent au système : Retour passe
        // par BackHandler. Seules les manettes et un vrai clavier vont au jeu.
        val dev = event.device
        if (!GamepadBridge.hasSticks(dev) && !GamepadBridge.isKeyboard(dev) && event.keyCode !in PAD_ONLY_KEYS)
            return super.dispatchKeyEvent(event)
        val ev = ctl.translate(event)
        if (ctl.onKey(ev)) return true
        return super.dispatchKeyEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ctl.onMotion(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onStart() { super.onStart(); ctl.onStart(); hideSystemUi() }
    override fun onStop() { super.onStop(); ctl.onStop() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        ctl.dispose()
        renderer.release()
        super.onDestroy()
    }

    companion object {
        /** Boutons de manette (certaines manettes Bluetooth sans sticks déclarés les envoient quand même). */
        private val PAD_ONLY_KEYS = (KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE).toSet()
    }
}
