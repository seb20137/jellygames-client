package org.jellygames.tv.lite

import android.graphics.Color
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.PlayRequest
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.core.stream.WebRtc
import org.jellygames.tv.lite.Ui.dp
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.jellygames.core.domain.R as DR

/** Lecteur Lite : vidéo plein écran, chargement, menu pause simple (sans chat ni salon). */
class PlayerActivity : ComponentActivity() {
    private lateinit var ctl: PlayerController
    private lateinit var renderer: SurfaceViewRenderer
    private lateinit var loading: FrameLayout
    private lateinit var loadText: TextView
    private lateinit var loadSub: TextView
    private lateinit var progress: ProgressCapsule
    private lateinit var spinner: Spinner
    private lateinit var loadButtons: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var toast: TextView
    private lateinit var pct: TextView
    private lateinit var hint: TextView
    private lateinit var noticeView: TextView
    private lateinit var chooser: FrameLayout
    private lateinit var adminBanner: TextView
    private var buttonsKey = ""
    private var page = "main"
    private var panelMode = ""      // "menu", "taken", "error", ""

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) {}
        override fun onInputDeviceChanged(id: Int) {}
        override fun onInputDeviceRemoved(id: Int) = ctl.onDeviceRemoved(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.fonts(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 30) window.setPreferMinimalPostProcessing(true)    // mode jeu (ALLM) de la TV
        volumeControlStream = AudioManager.STREAM_MUSIC
        Glide.get(this).clearMemory()      // la mémoire va à la vidéo

        val model = AppModel.instance
        ctl = PlayerController(model, PlayRequest.from(intent)) { finish() }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        renderer = SurfaceViewRenderer(this)
        root.addView(renderer, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER))
        renderer.init(WebRtc.egl.eglBaseContext, object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() { runOnUiThread { ctl.session.value?.onFirstFrame() } }
            override fun onFrameResolutionChanged(w: Int, h: Int, rotation: Int) {}
        })
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        renderer.setEnableHardwareScaler(true)
        // console portable / écran tactile : toucher l'image ouvre le menu pause
        renderer.setOnClickListener { ctl.toggleMenu() }

        loading = buildLoading()
        root.addView(loading, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        panel = Ui.vertical(this, 6).apply {
            setPadding(dp(22f), dp(22f), dp(22f), dp(22f))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(230, 28, 28, 30)); cornerRadius = dp(17f).toFloat()
                setStroke(dp(1f), Color.argb(64, 255, 255, 255))
            }
            visibility = View.GONE
        }
        root.addView(panel, FrameLayout.LayoutParams(dp(400f), Ui.WRAP, Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = dp(40f) })
        toast = Ui.text(this, "", Ui.Style.HEADLINE).apply {
            setPadding(dp(15f), dp(8f), dp(15f), dp(8f))
            background = Ui.pill(Color.argb(220, 40, 40, 44), dp(30f).toFloat())
            visibility = View.GONE
        }
        root.addView(toast, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(25f) })
        adminBanner = Ui.text(this, "", Ui.Style.HEADLINE).apply {
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            background = Ui.pill(Color.rgb(255, 149, 0), dp(30f).toFloat())
            setTextColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(adminBanner, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(22f) })
        chooser = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        root.addView(chooser, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        setContentView(root)
        hideSystemUi()

        observe()
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, null)
        ctl.start()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    // ---------------------------------------------------------------- chargement

    private fun buildLoading(): FrameLayout {
        val f = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val g = ctl.game
        val model = AppModel.instance
        if (g != null) {
            val bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.45f }
            f.addView(bg, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
            Ui.load(bg, model.client.backdropUrl(g), 640, 360)     // pas de flou : image réduite et assombrie
        }
        val col = Ui.vertical(this, 18).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val logo = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        val title = Ui.text(this, ctl.request.name, Ui.Style.PAGE, lines = 2).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        col.addView(logo, LinearLayout.LayoutParams(dp(380f), dp(130f)))
        col.addView(title)
        val logoUrl = g?.let { model.client.artUrl(it, "logo") } ?: if (g == null) model.client.logoUrl else null
        Ui.loadFit(logo, logoUrl, 760, 260) { logo.visibility = View.GONE; title.visibility = View.VISIBLE }
        spinner = Spinner(this)
        col.addView(spinner, LinearLayout.LayoutParams(dp(32f), dp(32f)))
        loadText = Ui.text(this, "", Ui.Style.TITLE3).apply { gravity = Gravity.CENTER }
        loadSub = Ui.text(this, "", Ui.Style.BODY, Color.argb(166, 255, 255, 255)).apply { gravity = Gravity.CENTER; maxWidth = dp(500f) }
        progress = ProgressCapsule(this)
        pct = Ui.text(this, "", Ui.Style.CAPTION, Ui.SECONDARY)
        col.addView(loadText)
        col.addView(loadSub)
        val bar = Ui.horizontal(this, 10).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(progress, LinearLayout.LayoutParams(dp(260f), dp(4f)))
        bar.addView(pct, LinearLayout.LayoutParams(dp(40f), Ui.WRAP))
        col.addView(bar)
        noticeView = Ui.text(this, "", Ui.Style.BODY, Color.rgb(255, 159, 10)).apply { gravity = Gravity.CENTER; visibility = View.GONE; maxWidth = dp(500f) }
        col.addView(noticeView)
        loadButtons = Ui.horizontal(this, 12)
        col.addView(loadButtons)
        hint = Ui.text(this, "", Ui.Style.CAPTION, Ui.TERTIARY)
        col.addView(hint)
        f.addView(col, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER))
        return f
    }

    private fun observe() {
        lifecycleScope.launch {
            combine(ctl.phase, ctl.padIndex) { ph, i -> ph to i }.collect { (ph, i) -> showChooser(ph, i) }
        }
        lifecycleScope.launch {
            combine(ctl.launchStatus, ctl.launchSub, ctl.launchProgress, ctl.launchError, ctl.session) { s, sub, p, e, ses ->
                arrayOf(s, sub, p, e, ses)
            }.collect { (s, sub, p, e, ses) ->
                if (ses != null) return@collect
                setLoading(s as String, sub as String, p as Float, e as String?)
                setButtons(e != null, false, null)
            }
        }
        lifecycleScope.launch {
            ctl.notice.collect { n -> noticeView.text = n ?: ""; noticeView.visibility = if (n == null) View.GONE else View.VISIBLE }
        }
        lifecycleScope.launch {
            ctl.session.collect { s ->
                if (s == null) return@collect
                s.setSink(renderer)
                observeSession(s)
            }
        }
        lifecycleScope.launch {
            ctl.loadingVisible.collect { v ->
                if (!v && loading.visibility == View.VISIBLE) loading.animate().alpha(0f).setDuration(400).withEndAction { loading.visibility = View.GONE }.start()
                if (v && loading.visibility != View.VISIBLE) { loading.animate().cancel(); loading.alpha = 1f; loading.visibility = View.VISIBLE; buttonsKey = "" }
            }
        }
        lifecycleScope.launch { ctl.menuOpen.collect { refreshPanel() } }
    }

    /** « Quelle manette utilises-tu ? » puis, pour une manette Nintendo, « Appuie sur le bouton A ». */
    private fun showChooser(ph: PlayerController.Phase, idx: Int) {
        if (ph == PlayerController.Phase.LAUNCH) { chooser.visibility = View.GONE; return }
        chooser.visibility = View.VISIBLE
        chooser.removeAllViews()
        val col = Ui.vertical(this, 18).apply { gravity = Gravity.CENTER_HORIZONTAL }
        if (ph == PlayerController.Phase.MEASURE) {
            col.addView(Ui.text(this, PlayerController.MEASURE_TEXT, Ui.Style.PAGE).apply { gravity = Gravity.CENTER })
            col.addView(Ui.text(this, PlayerController.MEASURE_SUB, Ui.Style.BODY, Ui.SECONDARY).apply { gravity = Gravity.CENTER; maxWidth = dp(520f) })
            col.addView(Ui.text(this, "Select ou Retour pour revenir au choix", Ui.Style.CAPTION, Ui.TERTIARY))
        } else {
            col.addView(Ui.text(this, "Quelle manette utilises-tu ?", Ui.Style.PAGE))
            val row = Ui.horizontal(this, 14)
            ctl.padOptions.forEachIndexed { i, o ->
                val sel = i == idx
                val card = Ui.vertical(this, 6).apply {
                    setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
                    background = Ui.pill(if (sel) Color.WHITE else Ui.FILL, dp(14f).toFloat())
                    addView(Ui.text(context, o.title, Ui.Style.TITLE3, if (sel) Color.BLACK else Color.WHITE))
                    addView(Ui.text(context, o.sub, Ui.Style.CAPTION, if (sel) Color.argb(160, 0, 0, 0) else Ui.SECONDARY))
                    if (sel) { scaleX = 1.05f; scaleY = 1.05f }
                }
                row.addView(card, LinearLayout.LayoutParams(dp(190f), Ui.WRAP))
            }
            col.addView(row)
            col.addView(Ui.text(this, "◀ ▶ pour choisir · A pour valider · Retour pour annuler", Ui.Style.CAPTION, Ui.TERTIARY))
        }
        chooser.addView(col, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER))
    }

    /** Boutons de l'écran de chargement : refaits seulement quand ils changent (le focus reste). */
    private fun setButtons(error: Boolean, stuck: Boolean, steamAccount: String?) {
        val key = "$error|$stuck|$steamAccount"
        if (key == buttonsKey) return
        buttonsKey = key
        loadButtons.removeAllViews()
        if (error) {
            val b = Ui.button(this, "Retour") { ctl.leave(false) }
            loadButtons.addView(b); b.requestFocus()
            hint.text = ""
            return
        }
        steamAccount?.let { acc -> loadButtons.addView(Ui.button(this, "🔑 Reconnecter Steam") { ctl.reconnectSteam(acc) }) }
        if (stuck) loadButtons.addView(Ui.button(this, "↻ Réessayer") { ctl.retry() })
        val cancel = Ui.button(this, "Annuler") { ctl.cancel() }
        loadButtons.addView(cancel)
        (if (steamAccount != null) loadButtons.getChildAt(0) else cancel).requestFocus()
        hint.text = ctl.cancelHint
    }

    private fun observeSession(s: StreamSession) {
        lifecycleScope.launch {
            combine(s.connected, s.status, s.control.loading) { c, st, l -> Triple(c, st, l) }.collect { (c, st, l) ->
                if (c) setLoading(l.text, l.sub, l.progress, null) else setLoading(st, "", 30f, null)
                setButtons(false, c && l.stuck, if (c) l.steamAccount else null)
            }
        }
        lifecycleScope.launch {
            s.control.spectate.collect { sp ->
                val a = sp?.admin
                adminBanner.visibility = if (a == null) View.GONE else View.VISIBLE
                adminBanner.text = when {
                    a == null -> ""
                    sp.adminControl == true -> "🛠 $a (administrateur) a pris la main sur ta session pour t'aider"
                    else -> "🛠 $a (administrateur) regarde ta session pour t'aider"
                }
            }
        }
        lifecycleScope.launch { combine(s.control.steamMenus, s.control.padType) { _, _ -> }.collect { if (panelMode == "menu") refreshPanel() } }
        lifecycleScope.launch { combine(s.slotTaken, s.fatalError) { _, _ -> }.collect { refreshPanel() } }
        lifecycleScope.launch {
            s.control.toast.collect { t -> toast.text = t ?: ""; toast.visibility = if (t == null) View.GONE else View.VISIBLE }
        }
        lifecycleScope.launch { s.control.quality.collect { if (panelMode == "menu") refreshPanel() } }
    }

    private fun setLoading(text: String, sub: String, p: Float, error: String?) {
        loadText.text = error ?: text
        loadSub.text = if (error != null) "" else sub
        loadSub.visibility = if (loadSub.text.isEmpty()) View.GONE else View.VISIBLE
        progress.value = p
        progress.visibility = if (error != null) View.GONE else View.VISIBLE
        pct.text = if (error == null && p > 0f && p < 100f) "${p.toInt()} %" else ""
        pct.visibility = progress.visibility
        spinner.visibility = if (error != null) View.GONE else View.VISIBLE
    }

    // ---------------------------------------------------------------- panneau (menu, erreurs)

    private fun refreshPanel() {
        val s = ctl.session.value
        val mode = when {
            s?.fatalError?.value != null -> "error"
            s?.slotTaken?.value == true -> "taken"
            ctl.menuOpen.value -> "menu"
            else -> ""
        }
        if (mode != panelMode && mode == "menu") page = "main"
        panelMode = mode
        panel.removeAllViews()
        if (mode.isEmpty() || s == null) { panel.visibility = View.GONE; return }
        panel.visibility = View.VISIBLE
        when (mode) {
            "error" -> {
                heading(s.fatalError.value!!)
                row("Réessayer", DR.drawable.ic_refresh) { s.reconnect() }
                row("Retour à la bibliothèque", DR.drawable.ic_chevron_left) { ctl.leave(false) }
            }
            "taken" -> {
                heading("Ta partie est ouverte sur un autre écran")
                info("Elle s'affiche déjà ailleurs (un navigateur, une autre TV…). Ferme-la là-bas : JellyGames prend le relais tout seul dans quelques secondes.")
                row("Réessayer", DR.drawable.ic_refresh) { s.reconnect() }
                row("Retour", DR.drawable.ic_chevron_left) { ctl.leave(false) }
                row("Arrêter la partie", DR.drawable.ic_stop, danger = true) { ctl.leave(true) }
            }
            else -> menuPage(s)
        }
        (0 until panel.childCount).map { panel.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
    }

    private fun menuPage(s: StreamSession) {
        val c = s.control
        when (page) {
            "main" -> {
                heading("Pause · ${ctl.request.name}")
                row("Reprendre", DR.drawable.ic_play_arrow) { ctl.closeMenu() }
                row("Ma manette : ${ctl.padLabel()}", DR.drawable.ic_sports_esports) { ctl.cyclePadType(); refreshPanel() }
                if (c.steamMenus.value) {
                    row("☰ Menu Steam", DR.drawable.ic_settings) { ctl.closeMenu(); c.steamKey("menu") }
                    row("⋯ Accès rapide Steam", DR.drawable.ic_settings) { ctl.closeMenu(); c.steamKey("qam") }
                }
                row("Manettes branchées", DR.drawable.ic_sync) { go("pads") }
                row("Qualité d'image", DR.drawable.ic_tv) { go("quality") }
                if (!c.isGuest) row("Redémarrer le jeu", DR.drawable.ic_refresh) { c.restartGame(); ctl.closeMenu() }
                row("Retour à la bibliothèque (la partie continue)", DR.drawable.ic_chevron_left) { ctl.leave(false) }
                row(if (c.isGuest) "Quitter la partie" else "Quitter le jeu", DR.drawable.ic_cancel, danger = true) { go("quit") }
            }
            "pads" -> {
                heading("Manettes")
                val players = s.gamepads.players
                if (players.isEmpty()) info("Aucune manette branchée au jeu : appuie sur un bouton pour la brancher.")
                players.forEach { (n, p) -> info("🎮 Joueur $p : $n") }
                row("Reconnecter la manette au jeu", DR.drawable.ic_sync) { s.gamepads.reconnect(); c.show("🎮 Manette reconnectée") }
                row("Retour", DR.drawable.ic_chevron_left) { go("main") }
            }
            "quality" -> {
                heading("Qualité d'image")
                if (c.quality.value == null) info("Chargement des réglages…") else {
                    row("Résolution : ${c.resLabel(c.wantedRes.value)}", DR.drawable.ic_tv) { c.cycleResolution(); refreshPanel() }
                    row("Débit : ${SessionControl.brLabel(c.wantedBitrate.value)}", DR.drawable.ic_sensors) { c.cycleBitrate(); refreshPanel() }
                    row("Images par seconde : ${SessionControl.fpsLabel(c.wantedFps.value)}", DR.drawable.ic_monitoring) { c.cycleFps(); refreshPanel() }
                    if (c.quality.value?.fixedResolution == true) info("La résolution et le débit Auto s'appliquent au prochain lancement du jeu.")
                }
                row("Retour", DR.drawable.ic_chevron_left) { go("main") }
            }
            "quit" -> {
                val idle = c.vmIdleMin.value
                if (idle != null && !c.isGuest) {
                    heading("Quitter le jeu ?")
                    info("Ce jeu tourne dans la VM de jeux. Si tu quittes, elle reste prête $idle min pour relancer vite, puis s'éteint et rend la carte graphique au serveur.")
                    row("Non, revenir", DR.drawable.ic_chevron_left) { go("main") }
                    row("Redémarrer le jeu (la VM reste allumée)", DR.drawable.ic_refresh) { c.restartGame(); ctl.closeMenu() }
                    row("Quitter, la VM reste prête", DR.drawable.ic_close) { ctl.leave(true) }
                    row("Quitter et éteindre la VM", DR.drawable.ic_power_settings_new, danger = true) { ctl.leave(true, vmOff = true) }
                } else {
                    heading(if (c.isGuest) "Quitter la partie ?" else "Quitter le jeu ?")
                    info(if (c.isGuest) "Tu quittes le salon, la partie continue pour l'hôte." else "La partie s'arrête (pense à sauvegarder dans le jeu).")
                    row("Non, revenir", DR.drawable.ic_chevron_left) { go("main") }
                    row(if (c.isGuest) "Oui, quitter" else "Oui, quitter le jeu", DR.drawable.ic_cancel, danger = true) { ctl.leave(true) }
                }
            }
        }
    }

    private fun go(p: String) { page = p; refreshPanel() }

    private fun heading(t: String) = panel.addView(Ui.text(this, t, Ui.Style.TITLE3, lines = 2).apply { setPadding(dp(4f), 0, 0, dp(8f)) })
    private fun info(t: String) = panel.addView(Ui.text(this, t, Ui.Style.BODY, Ui.SECONDARY).apply { setPadding(dp(4f), dp(2f), 0, dp(4f)) })
    private fun row(label: String, icon: Int, danger: Boolean = false, action: () -> Unit) {
        val b = Ui.button(this, label, icon, danger, action)
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
        b.maxLines = 1; b.ellipsize = android.text.TextUtils.TruncateAt.END
        panel.addView(b, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
    }

    // ---------------------------------------------------------------- entrées

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val ev = ctl.translate(event)
        if (ctl.onKey(ev)) return true
        return super.dispatchKeyEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ctl.onMotion(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            ctl.session.value == null -> if (ctl.launchError.value != null) ctl.leave(false) else ctl.cancel()
            ctl.loadingVisible.value && panelMode != "menu" -> ctl.cancel()
            panelMode == "menu" -> if (page != "main") go("main") else ctl.closeMenu()
            panelMode == "taken" || panelMode == "error" -> ctl.leave(false)
        }
    }

    override fun onStart() { super.onStart(); ctl.onStart(); hideSystemUi() }
    override fun onStop() { super.onStop(); ctl.onStop() }

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        ctl.dispose()
        renderer.release()
        super.onDestroy()
    }
}
