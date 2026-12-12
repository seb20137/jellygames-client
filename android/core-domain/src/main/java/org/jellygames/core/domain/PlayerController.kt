package org.jellygames.core.domain

import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jellygames.core.api.GameSession
import org.jellygames.core.api.Log
import org.jellygames.core.api.readable
import org.jellygames.core.stream.GamepadBridge
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.core.stream.StreamSettings
import kotlin.math.exp

/**
 * Le lecteur, sans interface : choix de la manette, démarrage (ou reprise) de la partie, attente,
 * stream, aiguillage des touches (jeu ou menu), annulation, reconnexion au retour dans l'app.
 * Chaque app (Full, Lite) l'affiche à sa façon.
 */
class PlayerController(val model: AppModel, val request: PlayRequest, private val onExit: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** CHOOSE_PAD : « Quelle manette utilises-tu ? » ; MEASURE : « Appuie sur le bouton A » ; LAUNCH : le reste. */
    enum class Phase { CHOOSE_PAD, MEASURE, LAUNCH }

    private val needsPad = request.setupPath == null && !request.resume && (request.liveId == null || request.role == "play")
    val phase = MutableStateFlow(if (needsPad) Phase.CHOOSE_PAD else Phase.LAUNCH)
    val padOptions: List<Pads.Option> = if (needsPad) Pads.options() else emptyList()
    val padIndex = MutableStateFlow(0)

    // Lancement (avant que l'URL du stream existe)
    val launchStatus = MutableStateFlow("Démarrage…")
    val launchSub = MutableStateFlow(request.liveId?.let { "Partie de ${request.liveUser ?: "?"}" } ?: "")
    val launchProgress = MutableStateFlow(2f)
    val launchError = MutableStateFlow<String?>(null)
    /** Message sous l'écran de chargement (ex. Steam à reconnecter par un administrateur). */
    val notice = MutableStateFlow<String?>(null)

    val session = MutableStateFlow<StreamSession?>(null)
    val menuOpen = MutableStateFlow(false)
    /** L'écran de chargement couvre la vidéo tant que le jeu n'est pas à l'écran (il peut revenir). */
    val loadingVisible = MutableStateFlow(true)
    /** Une erreur ou un message (place prise) est affiché : la manette revient à l'interface. */
    val overlay = MutableStateFlow(false)
    /** Le clavier Android est ouvert pour taper du texte dans le jeu. */
    val typing = MutableStateFlow(false)
    /** Taille de l'image reçue (= écran du serveur), pour placer les touchers. */
    @Volatile var frameW = 0
    @Volatile var frameH = 0

    val game = model.game(request.gameId)
    private var exiting = false
    private var backgrounded = false
    private val swallowedUps = HashSet<Int>()
    private val held = HashSet<Int>()
    private var launchJob: Job? = null
    private var streamJobs = mutableListOf<Job>()
    private var playInFlight = false
    private var padTouched = false
    private var padModel = ""
    /** La manette de la partie (choisie au lancement, ou changée dans le menu). */
    val chosen = MutableStateFlow<String?>(null)
    private var chosenPad: String?
        get() = chosen.value
        set(v) { chosen.value = v }
    private var measureAt = 0L
    private var lastHat = 0

    /** Retour ou B / ◯ selon la manette, sous « Annuler ». */
    val cancelHint: String
        get() = if (Pads.uiType(chosenPad ?: model.lastPadType) == "playstation") "◯ ou Retour" else "B ou Retour"

    fun start() {
        model.playing = true
        if (!needsPad) return startLaunch(null)
        // présélection : la manette de cette personne pour la manette branchée, sa marque, puis le serveur
        val local = Pads.preselect(model.profile.value?.pads.orEmpty(), model.lastPadType, padOptions)
        padIndex.value = padOptions.indexOfFirst { it.type == local }.coerceAtLeast(0)
        val known = Pads.connected().firstOrNull()?.let { model.profile.value?.pads?.get(Pads.model(it)) }
        if (model.config.skipKnownPad && known != null && padOptions.any { it.type == known }) {
            // déjà choisie par cette personne pour cette manette : changeable dans le menu (« Ma manette »)
            Log.info("Manette retenue pour ce profil : $known")
            return choosePad()
        }
        scope.launch {
            val server = model.client.me()?.padType ?: return@launch
            if (!padTouched && Pads.connected().isEmpty() && padOptions.none { it.type == "keyboard" }) {
                val t = Pads.uiType(server)
                padOptions.indexOfFirst { it.type == t }.takeIf { it >= 0 }?.let { padIndex.value = it }
            }
        }
    }

    // ---------------------------------------------------------------- choix de la manette

    private fun choosePad() {
        val opt = padOptions.getOrNull(padIndex.value) ?: Pads.XBOX
        val model0 = padModel.ifEmpty { Pads.model(Pads.connected().firstOrNull()) }
        model.rememberPad(model0, opt.type)
        if (opt.type != "nintendo") return startLaunch(opt.type)
        // Nintendo : par position ou déjà par lettre ? mesuré une fois par modèle de manette sur cet appareil
        model.prefs.nintendoMeasure(model0)?.takeIf { model0.isNotEmpty() }?.let { return startLaunch(it) }
        measureAt = System.currentTimeMillis()
        phase.value = Phase.MEASURE
    }

    private fun chooseKey(ev: KeyEvent): Boolean {
        if (GamepadBridge.hasSticks(ev.device)) padModel = Pads.model(ev.device)
        if (ev.action != KeyEvent.ACTION_DOWN || ev.repeatCount > 0) return true
        val dx = Pads.horizontal(ev)
        when {
            dx != 0 -> { padTouched = true; padIndex.value = (padIndex.value + dx).coerceIn(0, padOptions.size - 1) }
            Pads.isConfirm(ev.keyCode) -> { swallowedUps += ev.keyCode; choosePad() }
            Pads.isCancel(ev) -> { swallowedUps += ev.keyCode; exitNow() }
        }
        return true
    }

    private fun measureKey(ev: KeyEvent): Boolean {
        if (Pads.isCancel(ev) && ev.action == KeyEvent.ACTION_DOWN && ev.keyCode != KeyEvent.KEYCODE_BUTTON_B) {
            swallowedUps += ev.keyCode
            phase.value = Phase.CHOOSE_PAD
            return true
        }
        // le premier appui franc après que tout est relâché, venant d'une manette
        if (ev.action != KeyEvent.ACTION_DOWN || ev.repeatCount > 0 || !GamepadBridge.hasSticks(ev.device)) return true
        if (System.currentTimeMillis() - measureAt < 400 || held.size > 1) return true
        val type = when (ev.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> "nintendo_labels"   // bouton 0 : la plateforme donne déjà les lettres
            KeyEvent.KEYCODE_BUTTON_B -> "nintendo"          // bouton 1 : par position, le serveur inverse
            else -> return true
        }
        val m = Pads.model(ev.device)
        model.prefs.setNintendoMeasure(m, type)
        model.rememberPad(m, "nintendo")
        Log.info("Manette Nintendo ${ev.device?.name} : $type")
        swallowedUps += ev.keyCode
        startLaunch(type)
        return true
    }

    // ---------------------------------------------------------------- lancement

    private fun startLaunch(pad: String?) {
        chosenPad = pad
        if (pad != null) model.lastPadType = pad
        phase.value = Phase.LAUNCH
        launchJob = scope.launch { if (request.liveId != null) joinLive(pad) else launch(pad) }
    }

    private suspend fun launch(pad: String?) {
        val c = model.client
        val start = System.currentTimeMillis()
        try {
            playInFlight = true
            var s: GameSession = try {
                when {
                    request.setupPath != null -> c.setup(request.setupPath)
                    request.gameId != null && model.currentSession.value?.recompId != request.gameId -> c.play(request.gameId, pad)
                    else -> c.currentSession() ?: request.gameId?.let { c.play(it, pad) }
                        ?: return fail("Aucune partie en cours.")
                }
            } finally { playInFlight = false }
            if (exiting) { c.stopSession(); return finish() }   // annulé pendant que Play répondait
            Log.info("Session ${s.id ?: "?"} : ${s.status ?: "?"}")
            while (!s.isReady) {
                s.message?.takeIf { it.isNotEmpty() }?.let { launchStatus.value = it }
                val t = (System.currentTimeMillis() - start) / 1000.0
                launchProgress.value = maxOf(launchProgress.value, (28 * (1 - exp(-t / 25))).toFloat(), ((s.progress ?: 0.0) * 0.3).toFloat())
                if (s.status == "error" || s.status == "failed") return fail(s.message ?: "La partie n'a pas pu démarrer.")
                if (System.currentTimeMillis() - start > 300_000) return fail("Le jeu met trop de temps à démarrer.")
                delay(1000)
                s = c.currentSession() ?: return fail("La partie s'est arrêtée.")
            }
            val url = c.streamUrl(s.url) ?: return fail("Adresse du stream manquante.")
            launchStatus.value = "Connexion…"
            launchProgress.value = 30f
            openStream(url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.readable())
        }
    }

    /** Rejoindre / regarder : l'hôte accepte dans son jeu, on réinterroge toutes les 2 s. */
    private suspend fun joinLive(pad: String?) {
        val who = request.liveUser ?: "l'hôte"
        launchStatus.value = "Connexion à la partie de $who…"
        val deadline = System.currentTimeMillis() + 75_000
        try {
            var r = model.client.watch(request.liveId!!, request.role, pad)
            while (r.pending) {
                launchStatus.value = if (request.role == "play") "$who doit accepter que tu rejoignes la partie…"
                else "En attente de l'accord de $who…"
                if (System.currentTimeMillis() > deadline) return fail("$who n'a pas répondu.")
                delay(2000)
                r = model.client.watch(request.liveId, request.role, pad)
            }
            val url = model.client.streamUrl(r.url) ?: return fail("$who a refusé ou la partie est terminée.")
            Log.info("Rejoint la partie de $who (${request.role})")
            openStream(url)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.readable())
        }
    }

    private fun fail(msg: String) {
        Log.error("Lancement : $msg")
        launchError.value = msg
    }

    /** Réglages de départ imposés pour cette partie (app téléphone : profil, réseau mobile). null = préférences. */
    var settingsOverride: StreamSettings? = null

    /** Choix de la manette au toucher (téléphone). Sans manette physique, Nintendo se joue par position. */
    fun chooseByTouch(index: Int) {
        if (phase.value != Phase.CHOOSE_PAD) return
        padTouched = true
        padIndex.value = index.coerceIn(0, padOptions.size - 1)
        val opt = padOptions.getOrNull(padIndex.value) ?: return
        if (opt.type == "nintendo" && Pads.connected().isEmpty()) {
            model.lastPadType = "nintendo"
            return startLaunch("nintendo")
        }
        choosePad()
    }

    /** Retour pendant le choix de la manette (téléphone) : on sort sans rien lancer. */
    fun abandonChoice() = exitNow()

    private fun openStream(url: okhttp3.HttpUrl) {
        val settings = settingsOverride ?: StreamSettings.from(model.prefs, model.config.streamDefaults)
        val s = StreamSession(model.appContext, url, settings, model.prefs, model.config.social)
        s.gamepads.onMenu = { toggleMenu() }
        s.gamepads.remap = { dev -> PadLearn.mapFor(model, dev) }
        session.value = s
        s.start()
        // écran de chargement : retiré quand la vidéo est là et que le jeu est lancé ; il revient
        // pendant une question de Steam résolue, un redémarrage du jeu ou une reconnexion
        streamJobs += scope.launch {
            combine(s.connected, s.firstFrame, s.control.loading) { conn, frame, load ->
                conn && frame && (load.done || s.isGuest)
            }.collect { ready -> loadingVisible.value = !ready }
        }
        streamJobs += scope.launch {
            combine(combine(menuOpen, s.fatalError, s.slotTaken) { m, f, t -> Triple(m, f != null, t) }, loadingVisible, typing) { a, l, ty -> Triple(a, l, ty) }
                .collect { (t, l, ty) ->
                    val (m, f, taken) = t
                    overlay.value = f || taken
                    s.gamepads.paused = m || f || taken || l || ty
                }
        }
        // un ami demande à rejoindre : le menu s'ouvre tout seul
        streamJobs += scope.launch { s.control.request.collect { if (it != null) menuOpen.value = true } }
        // le jeu Steam s'est fermé : retour à la bibliothèque
        streamJobs += scope.launch {
            s.control.ended.collect { if (it && !exiting) { Log.info("Le jeu s'est fermé"); exiting = true; model.client.stopSession(); finish() } }
        }
        streamJobs += scope.launch { s.control.padType.collect { t -> if (t != null) { chosenPad = t; model.lastPadType = t } } }
    }

    // ---------------------------------------------------------------- menu et sortie

    fun toggleMenu() {
        if (session.value == null || loadingVisible.value) return
        menuOpen.value = !menuOpen.value
    }

    fun closeMenu() { menuOpen.value = false }

    /** « ⌨ Clavier » : le clavier Android tape du texte dans le jeu (noms, recherches, chat du jeu…). */
    fun openKeyboard() {
        if (session.value == null || loadingVisible.value) return
        menuOpen.value = false
        typing.value = true
    }

    fun closeKeyboard() { typing.value = false }

    /** Texte tapé : envoyé au jeu touche par touche. */
    fun type(text: String) { session.value?.typeText(text) }
    fun key(keysym: Int) { session.value?.keyTap(keysym) }

    /**
     * Écran tactile (console portable) : un doigt sur l'image = la souris du jeu (bouton gauche),
     * placée dans l'image en tenant compte des bandes noires. Sur Wii U, Cemu en fait le toucher
     * du GamePad. Renvoie false si le toucher n'est pas pour le jeu.
     */
    fun touch(action: Int, tx: Float, ty: Float, viewW: Int, viewH: Int): Boolean {
        val s = session.value ?: return false
        if (menuOpen.value || typing.value || overlay.value || loadingVisible.value) return false
        val fw = frameW; val fh = frameH
        if (fw <= 0 || fh <= 0 || viewW <= 0 || viewH <= 0) return false
        val scale = minOf(viewW.toFloat() / fw, viewH.toFloat() / fh)
        val ox = (viewW - fw * scale) / 2; val oy = (viewH - fh * scale) / 2
        val x = ((tx - ox) / scale).toInt().coerceIn(0, fw - 1)
        val y = ((ty - oy) / scale).toInt().coerceIn(0, fh - 1)
        when (action) {
            android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> s.mouse(x, y, 1)
            android.view.MotionEvent.ACTION_UP -> s.mouse(x, y, 0)
            android.view.MotionEvent.ACTION_CANCEL -> s.mouse(x, y, 0)
            else -> return true
        }
        return true
    }

    /** Quitter sans rien lancer (choix de la manette abandonné). */
    private fun exitNow() {
        if (exiting) return
        exiting = true
        finish()
    }

    /**
     * Annuler pendant le chargement (bouton, Retour, B) : la partie demandée est arrêtée sur le
     * serveur (Steam fermé, carte graphique libérée). Une partie reprise ou celle d'un ami : on sort.
     */
    fun cancel() {
        if (exiting) return
        exiting = true
        Log.info("Lancement annulé")
        scope.launch {
            val stops = request.liveId == null && !request.resume && launchError.value == null
            if (stops && playInFlight) return@launch      // launch() arrête la partie dès que Play répond
            launchJob?.cancel()
            if (stops) model.client.stopSession()
            finish()
        }
    }

    @Deprecated("cancel()", ReplaceWith("cancel()"))
    fun cancelLaunch() = cancel()

    /** Étape bien trop longue : arrêter la partie et relancer le même jeu. */
    fun retry() {
        if (exiting) return
        Log.info("Lancement relancé")
        scope.launch {
            launchJob?.cancel()
            dropStream()
            model.client.stopSession()
            delay(1000)
            launchError.value = null; notice.value = null
            launchStatus.value = "Démarrage…"; launchProgress.value = 2f
            startLaunch(chosenPad)
        }
    }

    /** Partie en clavier / souris : relancer pour jouer à la manette (nouveau choix). */
    fun relaunchWithPad() {
        if (exiting) return
        scope.launch {
            launchJob?.cancel()
            dropStream()
            model.client.stopSession()
            delay(1000)
            launchError.value = null
            launchStatus.value = "Démarrage…"; launchProgress.value = 2f
            padTouched = true
            padOptions.indexOfFirst { it.type == "xbox" }.takeIf { it >= 0 }?.let { padIndex.value = it }
            phase.value = if (needsPad) Phase.CHOOSE_PAD else Phase.LAUNCH
            if (!needsPad) startLaunch("xbox")
        }
    }

    private fun dropStream() {
        streamJobs.forEach { it.cancel() }; streamJobs.clear()
        session.value?.stop()
        session.value = null
        menuOpen.value = false
        overlay.value = false
        loadingVisible.value = true
    }

    /** « Ma manette » dans le menu : Xbox → PlayStation → Nintendo, appliqué tout de suite. */
    fun cyclePadType() {
        val c = session.value?.control ?: return
        val cur = Pads.uiType(c.padType.value ?: chosenPad) ?: "xbox"
        if (cur == "keyboard") return relaunchWithPad()
        val next = when (cur) { "xbox" -> "playstation"; "playstation" -> "nintendo"; else -> "xbox" }
        val m = Pads.model(Pads.connected().firstOrNull())
        val type = if (next == "nintendo") model.prefs.nintendoMeasure(m) ?: "nintendo" else next
        model.rememberPad(m, next)
        c.setPadType(type)
    }

    fun padLabel(): String = SessionControl.padLabel(session.value?.control?.padType?.value ?: chosenPad)

    /** Steam n'arrive pas à se connecter : le joueur le reconnecte lui-même s'il en a le droit. */
    fun reconnectSteam(account: String) {
        scope.launch {
            val acc = model.client.steamAccounts()?.accounts?.firstOrNull { it.id == account }
            if (acc == null) { notice.value = "Seul un administrateur peut reconnecter ce compte Steam : préviens-le."; return@launch }
            exiting = true
            dropStream()
            model.client.stopSession()
            val path = if (acc.mine == true) "/Games/Me/Steam/Setup" else "/Games/Admin/Recomps/${acc.id}/Setup"
            model.openSetup(model.appContext, path, "Steam")
            finish()
        }
    }

    /** `stop` : arrête la partie sur le serveur ; sinon elle continue (« Reprendre » la retrouve). */
    fun leave(stop: Boolean, vmOff: Boolean = false) {
        if (exiting) return
        exiting = true
        scope.launch {
            val s = session.value
            if (stop) {
                if (s != null) s.quit(vmOff) else model.client.stopSession()
            } else s?.stop()
            finish()
        }
    }

    private fun finish() {
        session.value?.stop()
        model.playing = false
        onExit()
    }

    fun reconnect() = session.value?.reconnect()

    // ---------------------------------------------------------------- cycle de vie

    fun onStop() {
        if (exiting) return
        backgrounded = true
        // l'app passe en arrière-plan : couper le son et la vidéo (on reconnecte au retour)
        session.value?.let { Log.info("App en arrière-plan : stream suspendu"); it.pause() }
    }

    fun onStart() {
        if (!backgrounded || exiting) return
        backgrounded = false
        Log.info("Retour dans l'app pendant la partie")
        session.value?.reconnect()
    }

    fun dispose() {
        session.value?.stop()
        model.playing = false
        scope.cancel()
    }

    // ---------------------------------------------------------------- entrées

    /** Les menus avec une manette Nintendo par position : A (à droite) valide, B (en bas) revient. */
    fun translate(ev: KeyEvent): KeyEvent = Pads.translate(ev, chosenPad ?: model.lastPadType)

    /**
     * Pendant la partie, tout va au jeu (manettes, clavier) et la télécommande n'ouvre que le menu.
     * Choix de manette, chargement, menu ou erreur : la main revient à l'interface.
     * Renvoie true si l'événement est pris.
     */
    fun onKey(ev: KeyEvent): Boolean {
        if (PadLearn.onKey(ev)) return true
        if (ev.action == KeyEvent.ACTION_DOWN) held += ev.keyCode else if (ev.action == KeyEvent.ACTION_UP) held -= ev.keyCode
        if (ev.action == KeyEvent.ACTION_UP && swallowedUps.remove(ev.keyCode)) return true
        when (phase.value) {
            Phase.CHOOSE_PAD -> return chooseKey(ev)
            Phase.MEASURE -> return measureKey(ev)
            Phase.LAUNCH -> {}
        }
        val s = session.value ?: return false
        if (typing.value) {
            // clavier ouvert : les touches vont au champ de texte ; Échap le ferme
            if (ev.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (ev.action == KeyEvent.ACTION_DOWN) closeKeyboard(); return true }
            return false
        }
        val uiActive = menuOpen.value || overlay.value || loadingVisible.value
        if (s.gamepads.handleKey(ev)) return true
        if (uiActive) {
            // Échap d'un clavier = retour (menu fermé, ou annuler pendant le chargement)
            if (ev.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (ev.action == KeyEvent.ACTION_DOWN) {
                    if (menuOpen.value) closeMenu() else if (loadingVisible.value) cancel()
                }
                return true
            }
            return false
        }
        if (ev.action == KeyEvent.ACTION_DOWN && ev.keyCode in MENU_KEYS) {
            swallowedUps += ev.keyCode
            toggleMenu()
        }
        return true          // la télécommande ne fait rien d'autre pendant la partie (Retour ne ferme pas)
    }

    fun onMotion(ev: MotionEvent): Boolean {
        if (PadLearn.onMotion(ev)) return true
        if (phase.value == Phase.CHOOSE_PAD && ev.source and android.view.InputDevice.SOURCE_JOYSTICK == android.view.InputDevice.SOURCE_JOYSTICK) {
            if (GamepadBridge.hasSticks(ev.device)) padModel = Pads.model(ev.device)
            val x = Pads.hatX(ev)
            if (x != 0 && x != lastHat) { padTouched = true; padIndex.value = (padIndex.value + x).coerceIn(0, padOptions.size - 1) }
            lastHat = x
            return true
        }
        if (phase.value != Phase.LAUNCH) return true
        if (typing.value) return false
        return session.value?.gamepads?.handleMotion(ev) ?: false
    }

    fun onDeviceRemoved(id: Int) { session.value?.gamepads?.onDeviceRemoved(id) }

    companion object {
        private val MENU_KEYS = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER)

        val padNames: List<String> get() = GamepadBridge.detected()

        const val MEASURE_TEXT = "Appuie sur le bouton A de ta manette"
        const val MEASURE_SUB = "Le bouton marqué A : sur une manette Nintendo, c'est celui de droite des quatre (pas X en haut, ni B en bas)."
    }
}
