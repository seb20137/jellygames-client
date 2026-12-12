package org.jellygames.tv

import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.PlayRequest
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.WebRtc
import org.jellygames.tv.ui.PlayerUi
import org.webrtc.EglRenderer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/** Lecteur : vidéo plein écran (SurfaceView, décodage matériel), chargement, menu en verre. */
class PlayerActivity : ComponentActivity() {
    lateinit var ctl: PlayerController
    lateinit var renderer: SurfaceViewRenderer
    /** Image réduite de la vidéo, pour le verre flouté du menu. */
    val snapshot = mutableStateOf<Bitmap?>(null)
    /** Dernier toucher de l'écran (Retroid) : les boutons ⌨ / ☰ réapparaissent 3 s. */
    val touchTick = androidx.compose.runtime.mutableLongStateOf(0L)
    /** Page du menu à ouvrir (ex. « salon » depuis le panneau de chat de la Retroid). */
    val menuPage = mutableStateOf<String?>(null)

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) {}
        override fun onInputDeviceChanged(id: Int) {}
        override fun onInputDeviceRemoved(id: Int) = ctl.onDeviceRemoved(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 30) window.setPreferMinimalPostProcessing(true)     // mode jeu (ALLM) de la TV
        volumeControlStream = AudioManager.STREAM_MUSIC
        SingletonImageLoader.get(this).memoryCache?.trimToSize(32L * 1024 * 1024)

        ctl = PlayerController(AppModel.instance, PlayRequest.from(intent)) { finish() }
        // Retroid : les sticks aux couleurs de la console du jeu
        ctl.game?.let { g -> val c = org.jellygames.tv.ui.consoleGradient(g.group); StickLeds.set(c.first().toArgb(), c.last().toArgb()) }
        renderer = SurfaceViewRenderer(this).apply {
            init(WebRtc.egl.eglBaseContext, object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() { runOnUiThread { ctl.session.value?.onFirstFrame() } }
                override fun onFrameResolutionChanged(w: Int, h: Int, rotation: Int) {
                    if (rotation % 180 == 0) { ctl.frameW = w; ctl.frameH = h } else { ctl.frameW = h; ctl.frameH = w }
                }
            })
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
            if (BuildConfig.HANDHELD) {
                // Retroid : un doigt sur l'image = la souris du jeu (le toucher du GamePad sur Wii U) ;
                // le menu s'ouvre par le bouton ☰ flottant ou la manette
                @Suppress("ClickableViewAccessibility")
                setOnTouchListener { v, e ->
                    if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) touchTick.longValue = System.currentTimeMillis()
                    ctl.touch(e.actionMasked, e.x, e.y, v.width, v.height)
                }
            } else {
                // TV : toucher l'image ouvre le menu pause
                setOnClickListener { ctl.toggleMenu() }
            }
        }
        setContent {
            BackHandler { onBack() }
            PlayerUi(this)
        }
        hideSystemUi()
        lifecycleScope.launch { ctl.session.collect { it?.setSink(renderer) } }
        // capture réduite de la vidéo pendant que le menu est ouvert (verre flouté)
        lifecycleScope.launch {
            combine(ctl.menuOpen, ctl.overlay) { m, o -> m || o }.collect { open ->
                if (!open) return@collect
                while (isActive && (ctl.menuOpen.value || ctl.overlay.value)) {
                    grabFrame()
                    delay(300)
                }
            }
        }
        // Retroid, LED « couleur du jeu » : une image minuscule toutes les 0,7 s, sa couleur dominante aux sticks
        if (BuildConfig.HANDHELD) {
            StickLeds.load(org.jellygames.core.domain.AppModel.instance.prefs)
            StickLeds.resetLive()
            lifecycleScope.launch {
                while (isActive) {
                    delay(700)
                    if (StickLeds.mode != "game" || ctl.loadingVisible.value || ctl.session.value?.firstFrame?.value != true) continue
                    renderer.addFrameListener(EglRenderer.FrameListener { bmp -> runCatching { StickLeds.fromFrame(bmp) } }, 0.05f)
                }
            }
        }
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, null)
        ctl.start()
    }

    private fun grabFrame() {
        if (ctl.loadingVisible.value) return
        renderer.addFrameListener(EglRenderer.FrameListener { bmp ->
            val blurred = Blur.box(bmp, 3, 2)
            runOnUiThread { if (!isDestroyed) snapshot.value = blurred }
        }, 0.1f)
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    /** Retour : pages du menu gérées par l'interface ; ici le reste. */
    var menuBack: (() -> Boolean)? = null

    private fun onBack() {
        val s = ctl.session.value
        when {
            ctl.typing.value -> ctl.closeKeyboard()
            s == null -> if (ctl.launchError.value != null) ctl.leave(false) else ctl.cancel()
            ctl.loadingVisible.value && !ctl.menuOpen.value -> ctl.cancel()
            ctl.menuOpen.value -> if (menuBack?.invoke() != true) ctl.closeMenu()
            ctl.overlay.value -> ctl.leave(false)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Retroid : les boutons de volume de la console règlent le son (jamais envoyés au jeu)
        if (BuildConfig.HANDHELD && event.keyCode in VOLUME_KEYS) return super.dispatchKeyEvent(event)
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

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        ctl.dispose()
        renderer.release()
        super.onDestroy()
    }

    companion object {
        private val VOLUME_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
    }
}
