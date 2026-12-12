package org.jellygames.core.stream

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jellygames.core.api.FlexString
import org.jellygames.core.api.Http
import org.jellygames.core.api.JsonConfig
import org.jellygames.core.api.Prefs
import org.jellygames.core.api.awaitText

/** Routes du menu en jeu de la session ({P}/__jg/…), comme `jg-overlay.js` du navigateur. */
class SessionControl(
    private val prefix: String,
    val isGuest: Boolean,
    private val prefs: Prefs,
    /** Chat et salon (Full) ; la Lite s'en passe. */
    private val social: Boolean,
    private val scope: CoroutineScope,
    private val send: (String) -> Unit,
) {
    @Serializable data class Res(val label: String, val value: String)
    @Serializable data class Defaults(val resolution: String? = null, val bitrate: Int? = null, val framerate: Int? = null)
    @Serializable data class Quality(
        val defaults: Defaults? = null,
        val resolutions: List<Res> = emptyList(),
        val bitrates: List<Int> = emptyList(),
        val framerates: List<Int> = emptyList(),
        @SerialName("adaptive_available") val adaptiveAvailable: Boolean? = null,
        @SerialName("fixed_resolution") val fixedResolution: Boolean? = null,
        val current: String? = null,
        @SerialName("current_framerate") val currentFramerate: Int? = null,
        val adaptive: Boolean? = null,
    )
    @Serializable data class Player(val name: String, val pad: Int? = null)
    @Serializable data class JoinRequest(val id: FlexString, val name: String, val pad: Int? = null, val role: String? = null) {
        val wantsToPlay get() = role == "play"
    }
    @Serializable data class Spectate(
        val available: Boolean? = null,
        val mode: String? = null,
        val viewers: List<String>? = null,
        val requests: List<JoinRequest>? = null,
        @SerialName("max_players") val maxPlayers: Int? = null,
        val players: List<Player>? = null,
        /** Un administrateur regarde la session pour aider (dépannage), ou a pris la main. */
        val admin: String? = null,
        @SerialName("admin_control") val adminControl: Boolean? = null,
        /** Refusés ces 10 dernières minutes : on peut encore les laisser entrer. */
        val refused: List<JoinRequest>? = null,
    ) {
        val watchers get() = (viewers ?: emptyList()).filter { v -> players.orEmpty().none { it.name == v } }
        val count get() = players.orEmpty().size + watchers.size
    }
    @Serializable data class ChatMessage(val id: Int, val kind: String? = null, val who: String? = null, val text: String? = null,
                                         val voice: String? = null, val dur: Double? = null)
    @Serializable data class Chat(val open: Boolean? = null, val me: String? = null, val messages: List<ChatMessage> = emptyList())
    @Serializable private data class Info(
        val vm: Boolean? = null,
        @SerialName("vm_idle_min") val vmIdleMin: Int? = null,
        @SerialName("steam_menus") val steamMenus: Boolean? = null,
        @SerialName("pad_type") val padType: String? = null,
    )
    @Serializable private data class Stage(
        val stage: String? = null,
        val setup: Boolean? = null,
        val steam: Boolean? = null,
        @SerialName("steam_account") val steamAccount: String? = null,
    )

    /**
     * L'écran de chargement. `done` = caché (le jeu est à l'écran) ; il peut revenir (question de
     * Steam, redémarrage). `stuck` = étape bien plus longue que d'habitude (Réessayer / Annuler).
     * `steamAccount` = Steam n'arrive pas à se connecter avec ce compte (Reconnecter Steam).
     */
    data class Loading(
        val text: String, val sub: String, val progress: Float, val done: Boolean,
        val stuck: Boolean = false, val steamAccount: String? = null,
    )

    // État publié
    val quality = MutableStateFlow<Quality?>(null)
    val wantedRes = MutableStateFlow<String?>(null)
    val wantedFps = MutableStateFlow<Int?>(null)
    /** 0 = auto. */
    val wantedBitrate = MutableStateFlow<Int?>(null)
    val spectate = MutableStateFlow<Spectate?>(null)
    /** Demande à rejoindre / regarder en attente. */
    val request = MutableStateFlow<JoinRequest?>(null)
    val chatOpen = MutableStateFlow(false)
    val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val toast = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(Loading("Préparation de la session…", "", 30f, false))
    /** Jeu dans la VM de jeux : minutes pendant lesquelles elle reste prête après « Quitter ». */
    val vmIdleMin = MutableStateFlow<Int?>(null)
    /** Le jeu Steam s'est fermé (quitté depuis son menu, ou plantage) : retour à la bibliothèque. */
    val ended = MutableStateFlow(false)
    /** Menus Steam en jeu disponibles (mode jeu de Steam). */
    val steamMenus = MutableStateFlow(false)
    /** Manette de la partie : xbox, playstation, nintendo, nintendo_labels ou keyboard. */
    val padType = MutableStateFlow<String?>(null)

    private var chatSince = 0
    private var pollJob: Job? = null
    private var stageJob: Job? = null
    private var toastJob: Job? = null
    private val answered = HashSet<String>()

    private fun url(path: String) = "$prefix/__jg/$path"

    private suspend fun getText(path: String): String? = runCatching {
        Http.client.newCall(Request.Builder().url(url(path)).build()).awaitText().let { r ->
            if (r.code == 200) r.body else null
        }
    }.getOrNull()

    private suspend inline fun <reified T> get(path: String): T? =
        getText(path)?.let { runCatching { JsonConfig.decodeFromString<T>(it) }.getOrNull() }

    private suspend fun post(path: String, json: JsonElement? = null): String? = runCatching {
        val body = (json?.toString() ?: "").toRequestBody(if (json != null) "application/json".toMediaType() else null)
        Http.client.newCall(Request.Builder().url(url(path)).post(body).build()).awaitText().let { r ->
            if (r.isSuccessful) r.body else null
        }
    }.getOrNull()

    fun show(text: String) {
        toast.value = text
        toastJob?.cancel()
        toastJob = scope.launch { delay(3500); if (toast.value == text) toast.value = null }
    }

    // ---- Démarrage / suivi ----

    fun start() {
        scope.launch { loadQuality() }
        if (isGuest) {
            loading.value = Loading("Connexion à la partie…", "", 30f, true)
        } else {
            stageJob = scope.launch { watchStage() }
            scope.launch { loadInfo() }
        }
        pollJob = scope.launch {
            while (isActive) {
                poll()
                delay(2000)
            }
        }
    }

    fun stop() {
        pollJob?.cancel(); pollJob = null
        stageJob?.cancel(); stageJob = null
    }

    private suspend fun loadInfo() {
        val i = get<Info>("info") ?: return
        if (i.vm == true) vmIdleMin.value = i.vmIdleMin ?: 10
        steamMenus.value = i.steamMenus == true
        padType.value = i.padType
    }

    private suspend fun watchStage() {
        var gameUp = false
        var shown = 30f
        var cur = ""
        var stageAt = System.currentTimeMillis()
        while (scope.isActive) {
            val st = get<Stage>("stage")
            if (st == null) { delay(3000); continue }
            if (st.setup == true) {
                loading.value = Loading("C'est parti !", "", 100f, false)
                delay(400)
                loading.value = loading.value.copy(done = true)
                return
            }
            val stage = st.stage ?: "session"
            // les jeux Steam restent surveillés pendant la partie : une question de Steam, ou la fin du jeu
            if (stage == "game" || stage == "dialog") {
                if (!gameUp) {
                    gameUp = true
                    loading.value = Loading(if (stage == "game") "C'est parti !" else "", "", 100f, false)
                    delay(400)
                    loading.value = loading.value.copy(done = true)
                }
                if (st.steam != true) return
                delay(2000); continue
            }
            if (stage == "ended") { ended.value = true; return }
            if (gameUp) { gameUp = false; shown = 30f; cur = "" }      // après une question ou un redémarrage
            if (stage == "steam-login") {
                loading.value = Loading("Steam n'arrive pas à se connecter",
                    "Steam a déconnecté ce compte (mot de passe changé, connexion expirée…). Reconnecte-le avec « Reconnecter Steam », ou préviens un administrateur.",
                    shown, false, steamAccount = st.steamAccount ?: "")
                delay(3000); continue
            }
            if (stage.startsWith("shaders:")) {
                val p = stage.substringAfter(':').toFloatOrNull() ?: 0f
                shown = maxOf(shown, 45f + p * 0.3f)
                loading.value = Loading("Steam prépare les shaders du jeu… ${p.toInt()} %",
                    "Une seule fois par jeu (et après une mise à jour). Peut être long pour les gros jeux.", shown, false)
                delay(3000); continue
            }
            val key = if (STAGES.containsKey(stage)) stage else "session"
            if (key != cur) { cur = key; stageAt = System.currentTimeMillis() }
            val s = STAGES.getValue(key)
            val dt = System.currentTimeMillis() - stageAt
            // vers la part de l'étape suivante, de plus en plus lentement : bouge à chaque tour, ne l'atteint jamais
            shown = maxOf(shown, s.from + (s.to - 1 - s.from) * (1 - kotlin.math.exp(-dt / 45_000.0)).toFloat())
            val stuck = dt > s.longMin * 60_000L
            loading.value = if (stuck) Loading("Ça prend plus longtemps que prévu…", "${s.text} — tu peux réessayer ou annuler.", shown, false, stuck = true)
            else Loading(s.text, if (dt > 20_000) s.later else "", shown, false)
            delay(1500)
        }
    }

    private suspend fun poll() {
        if (!isGuest) get<Spectate>("spectate")?.let { s ->
            spectate.value = s
            val pending = s.requests.orEmpty().filter { it.id.value !in answered }
            val cur = request.value
            if (cur != null && pending.none { it.id == cur.id }) request.value = null     // demande expirée
            if (request.value == null && social) request.value = pending.firstOrNull()
        }
        if (!social) return
        get<Chat>("chat?since=$chatSince")?.let { c ->
            val open = c.open ?: false
            if (open != chatOpen.value) {
                chatOpen.value = open
                if (!open) { messages.value = emptyList(); chatSince = 0 }
            }
            if (c.messages.isNotEmpty()) {
                val fresh = chatSince > 0
                messages.value = (messages.value + c.messages).takeLast(30)
                chatSince = c.messages.last().id
                if (fresh) c.messages.lastOrNull { it.kind != "sys" && it.who != c.me }?.let { m ->
                    show("💬 ${m.who ?: "?"} : ${if (m.kind == "voice") "🎤 message vocal" else m.text.orEmpty()}")
                }
            }
        }
    }

    // ---- Qualité d'image ----

    suspend fun loadQuality() {
        val q = get<Quality>("quality") ?: return
        quality.value = q
        val fixed = q.fixedResolution == true
        wantedRes.value = if (fixed) q.current else prefs.resolution(q.defaults?.resolution ?: "1920x1080")
        wantedFps.value = if (fixed) q.currentFramerate else prefs.fps(q.defaults?.framerate ?: 60)
        wantedBitrate.value = if (q.adaptive == true) 0 else prefs.bitrate(q.defaults?.bitrate ?: 0)
    }

    fun resLabel(v: String?): String = v?.let { r -> quality.value?.resolutions?.firstOrNull { it.value == r }?.label ?: r } ?: "—"

    private fun <T> next(list: List<T>, cur: T?): T? {
        if (list.isEmpty()) return null
        val i = list.indexOf(cur)
        return if (i < 0) list.first() else list[(i + 1) % list.size]
    }

    fun cycleResolution() {
        val q = quality.value ?: return
        val r = next(q.resolutions.map { it.value }, wantedRes.value) ?: return
        wantedRes.value = r
        prefs.setResolution(r)
        if (q.fixedResolution == true) {
            scope.launch { post("quality", buildJsonObject { put("resolution", r) }) }
            if (r != q.current) show("🖥 ${resLabel(r)} : appliquée au prochain lancement du jeu")
        } else {
            send("_arg_resize,true,$r")
            scope.launch { delay(1500); send("_arg_resize,false,$r") }
        }
    }

    fun cycleFps() {
        val q = quality.value ?: return
        val f = next(q.framerates, wantedFps.value) ?: return
        wantedFps.value = f
        prefs.setFps(f)
        if (q.fixedResolution == true) {
            scope.launch { post("quality", buildJsonObject { put("framerate", f); put("adaptive", wantedBitrate.value == 0) }) }
            show("🎞 ${fpsLabel(f)} : l'image revient dans un instant…")
        } else send("_arg_fps,$f")
    }

    fun cycleBitrate() {
        val q = quality.value ?: return
        val list = (if (q.adaptiveAvailable == true) listOf(0) else emptyList()) + q.bitrates
        val b = next(list, wantedBitrate.value) ?: return
        val wasAuto = wantedBitrate.value == 0
        wantedBitrate.value = b
        prefs.setBitrate(b)
        if (b != 0) send("vb,$b")
        if (q.fixedResolution == true && (b == 0) != wasAuto) {
            scope.launch { post("quality", buildJsonObject { put("framerate", wantedFps.value ?: 60); put("adaptive", b == 0) }) }
            show("📶 Débit ${if (b == 0) "Auto" else "fixe"} : appliqué au prochain lancement du jeu")
        }
    }

    // ---- Salon ----

    private fun specPost(body: JsonObject, msg: String?) {
        scope.launch {
            val r = post("spectate", body)
            val s = r?.let { runCatching { JsonConfig.decodeFromString<Spectate>(it) }.getOrNull() }
            if (s != null) { spectate.value = s; msg?.let { show(it) } } else show("Impossible de changer ce réglage")
        }
    }

    fun cycleSpectateMode() {
        val cur = spectate.value?.mode ?: "ask"
        val n = MODES[(MODES.indexOf(cur).coerceAtLeast(0) + 1) % MODES.size]
        specPost(buildJsonObject { put("mode", n) }, mapOf(
            "ask" to "👀 On te demandera avant que quelqu'un regarde",
            "always" to "👀 Tout le monde peut regarder sans demander",
            "never" to "🔒 Personne ne peut regarder ta partie",
        )[n])
    }

    fun kick(name: String) = specPost(buildJsonObject { put("kick", name) }, "$name a quitté le salon")
    fun stopSpectators() = specPost(buildJsonObject { put("stop", true) }, "🚫 Les spectateurs ont été arrêtés")

    fun answer(accept: Boolean) {
        val r = request.value ?: return
        answered += r.id.value
        request.value = null
        val id: JsonPrimitive = r.id.value.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(r.id.value)
        specPost(buildJsonObject { put("answer", id); put("accept", accept) },
            if (accept) (if (r.wantsToPlay) "🎮 ${r.name} rejoint la partie" else "👀 ${r.name} va regarder ta partie")
            else "${r.name} ne ${if (r.wantsToPlay) "jouera" else "regardera"} pas")
    }

    /** Un refus par erreur : laisser entrer la personne (elle réessaie et entre directement). */
    fun allow(r: JoinRequest) {
        val id: JsonPrimitive = r.id.value.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(r.id.value)
        specPost(buildJsonObject { put("answer", id); put("accept", true) },
            if (r.wantsToPlay) "🎮 ${r.name} peut rejoindre la partie : qu'il réessaie" else "👀 ${r.name} peut regarder : qu'il réessaie")
    }

    // ---- Chat ----

    /** Un message vocal (AAC, audio/mp4), `dur` en secondes. */
    fun sendVoice(bytes: ByteArray, dur: Double, type: String = "audio/mp4") {
        scope.launch {
            val ok = runCatching {
                Http.client.newCall(Request.Builder().url(url("voice?dur=" + String.format(java.util.Locale.ROOT, "%.1f", dur)))
                    .post(bytes.toRequestBody(type.toMediaType())).build()).awaitText().isSuccessful
            }.getOrDefault(false)
            if (ok) poll() else show("Le message vocal n'est pas parti")
        }
    }

    /** Adresse d'un message vocal reçu, pour le lire. */
    fun voiceUrl(id: String) = url("voice/$id")

    fun say(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        scope.launch { post("chat", buildJsonObject { put("text", t) }); poll() }
    }

    // ---- Partie ----

    /** Ouvre le menu Steam (`menu`) ou l'accès rapide (`qam`) par-dessus le jeu. */
    fun steamKey(which: String) { scope.launch { post("steam-key?which=$which") } }

    /** Change la manette de la partie, appliqué tout de suite par le serveur. */
    fun setPadType(type: String) {
        padType.value = type
        scope.launch { post("pad-type?type=$type") }
        show("🎮 Manette : ${padLabel(type)}")
    }

    fun restartGame() {
        show("🔄 Redémarrage du jeu…")
        scope.launch { post("restart") }
    }

    /** Quitter : l'hôte arrête la partie, un invité quitte seulement le salon. */
    suspend fun quit(vmOff: Boolean) {
        stop()
        post(if (isGuest) "leave" else if (vmOff) "quit?vm=off" else "quit")
    }

    companion object {
        val MODES = listOf("ask", "always", "never")
        fun modeLabel(m: String?) = when (m) {
            "always" -> "Tout le monde, sans demander"
            "never" -> "Personne"
            else -> "On me demande"
        }
        fun padLabel(t: String?) = when (t) {
            "playstation" -> "PlayStation"; "nintendo", "nintendo_labels" -> "Nintendo"; "keyboard" -> "Clavier / souris"; else -> "Xbox"
        }
        fun fpsLabel(f: Int?) = when (f) { null -> "—"; 0 -> "Illimité"; else -> "$f images/s" }
        fun brLabel(b: Int?) = when (b) { null -> "—"; 0 -> "Auto"; else -> "${b / 1000} Mb/s" }

        val QUICK = listOf("👍", "😂", "🔥", "❤️", "😮", "👏", "💀", "🎉", "GG ! 🎉", "Bien joué ! 👏", "Merci ! 🙏",
            "Regarde ça ! 👀", "Aide-moi ! 🆘", "Je reviens ⏳", "Trop fort 😎", "Bonne nuit 😴")

        private class Step(val from: Float, val to: Float, val text: String, val later: String, val longMin: Int)
        //            départ → plafond, texte, sous-texte après 20 s, trop long après (min) — comme jg-overlay.js
        private val STAGES = mapOf(
            "session" to Step(30f, 40f, "Préparation de la session…", "Le serveur prépare la partie, encore quelques secondes…", 3),
            "steam" to Step(40f, 78f, "Démarrage de Steam…", "Steam démarre et se connecte. Le premier lancement de la journée peut prendre un peu plus de temps, merci de patienter…", 6),
            "install" to Step(50f, 78f, "Premier lancement : installation des composants Windows…", "Ça n'arrive qu'une fois par joueur et par jeu, et peut prendre quelques minutes.", 20),
            "proton" to Step(60f, 80f, "Préparation de Proton…", "Premier lancement de ce jeu avec Proton : Windows se prépare pour lui, ça peut prendre une ou deux minutes.", 10),
            "starting" to Step(80f, 98f, "Lancement du jeu…", "Le jeu démarre. Les gros jeux peuvent mettre une minute à s'afficher.", 6),
        )
    }
}
