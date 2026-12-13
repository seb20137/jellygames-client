package org.jellygames.core.stream

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.Request
import org.jellygames.core.api.Http
import org.jellygames.core.api.JsonConfig
import org.jellygames.core.api.Log
import org.jellygames.core.api.Prefs
import org.jellygames.core.api.awaitText
import org.webrtc.DataChannel
import org.webrtc.PeerConnection
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Une partie : TURN, deux connexions Selkies (vidéo + canal de données, audio), manettes, menu.
 * `streamUrl` = https://hôte/s/<jeton>/ (éventuellement ?guest=N ou ?spectator=1).
 * À utiliser depuis le fil principal.
 */
class StreamSession(
    context: Context,
    val streamUrl: HttpUrl,
    private val settings: StreamSettings,
    prefs: Prefs,
    social: Boolean,
) {
    val status = MutableStateFlow("Connexion au stream…")
    val connected = MutableStateFlow(false)
    /** Première image vidéo affichée. */
    val firstFrame = MutableStateFlow(false)
    val fatalError = MutableStateFlow<String?>(null)
    /** La partie est déjà affichée sur un autre écran (place de joueur prise). */
    val slotTaken = MutableStateFlow(false)

    private val appContext = context.applicationContext
    private val wifiLocks = WifiLocks(appContext)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val guest = streamUrl.queryParameter("guest")?.toIntOrNull()
    private val spectator = streamUrl.queryParameter("spectator") == "1"
    val isGuest get() = guest != null || spectator

    val gamepads = GamepadBridge(guest, spectator)

    /** Préfixe P = https://hôte/s/<jeton> (sans / final, sans paramètres). */
    private val prefix: String = streamUrl.newBuilder().query(null).build().toString().trimEnd('/')
    private val signallingUrl: String = prefix.replaceFirst("http", "ws") + "/webrtc/signalling/"

    val control = SessionControl(prefix, isGuest, prefs, social, scope) { send(it) }
    /** Micro ouvert du salon. */
    val mic = LiveMic(prefix.replaceFirst("http", "ws") + "/__jg/mic")

    private var video: SelkiesPeer? = null
    private var audio: SelkiesPeer? = null
    private var channel: DataChannel? = null
    private var channelReady = false
    private var iceServers: List<PeerConnection.IceServer> = emptyList()
    private var track: VideoTrack? = null
    private var sink: VideoSink? = null
    private var stopped = false

    /** La vue vidéo (SurfaceViewRenderer) : branchée sur la piste dès qu'elle arrive. */
    fun setSink(s: VideoSink?) {
        if (s === sink) return
        sink?.let { old -> track?.let { runCatching { it.removeSink(old) } } }
        sink = s
        s?.let { new -> track?.addSink(new) }
    }

    fun start() {
        wifiLocks.acquire()
        control.start()
        Log.info("Stream : $prefix")
        scope.launch {
            val ice = runCatching { fetchIceServers() }.getOrElse {
                Log.error("TURN : ${it.message}")
                status.value = "Configuration TURN indisponible, tentative en direct…"
                listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
            }
            if (!stopped) startPeers(ice)
        }
    }

    private suspend fun fetchIceServers(): List<PeerConnection.IceServer> {
        val text = Http.client.newCall(Request.Builder().url("$prefix/turn").build()).awaitText().let { r ->
            if (r.code != 200) error("HTTP ${r.code}")
            r.body
        }
        val servers = (JsonConfig.parseToJsonElement(text) as JsonObject)["iceServers"] as JsonArray
        val out = servers.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val urls = when (val u = o["urls"]) {
                is JsonArray -> u.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> listOfNotNull(u.contentOrNull)
                else -> emptyList()
            }
            if (urls.isEmpty()) return@mapNotNull null
            val b = PeerConnection.IceServer.builder(urls)
            val user = (o["username"] as? JsonPrimitive)?.contentOrNull
            val cred = (o["credential"] as? JsonPrimitive)?.contentOrNull
            if (user != null && cred != null) b.setUsername(user).setPassword(cred)
            b.createIceServer()
        }
        Log.info("TURN : ${out.size} serveur(s) ICE")
        return out
    }

    /** « Réessayer » ou retour dans l'app : nouvelles connexions vidéo et audio, même session. */
    fun reconnect() {
        if (stopped) return
        Log.info("Reconnexion du stream")
        closePeers()
        fatalError.value = null
        connected.value = false
        status.value = "Reconnexion au stream…"
        if (iceServers.isEmpty()) start() else startPeers(iceServers)
    }

    /** L'app passe en arrière-plan : on coupe son et vidéo ; reconnect() au retour. */
    fun pause() {
        if (stopped) return
        closePeers()
        connected.value = false
        status.value = "En pause"
    }

    private fun startPeers(ice: List<PeerConnection.IceServer>) {
        iceServers = ice
        val factory = WebRtc.factory(appContext)
        val v = SelkiesPeer(1, signallingUrl, ice, factory, settings.resolution, settings.stats)
        v.onVideoTrack = { t -> attachTrack(t) }
        v.onDataChannel = { ch -> attach(ch) }
        v.onState = { s -> status.value = s }
        v.onConnected = { connected.value = true }
        v.onFailed = { s -> fatalError.value = s }
        v.onSlotTaken = {
            if (!slotTaken.value) Log.info("Place de joueur prise par un autre écran")
            slotTaken.value = true
        }
        v.onRegistered = { slotTaken.value = false }
        v.onWillClose = { detachVideo() }

        val a = SelkiesPeer(3, signallingUrl, ice, factory, settings.resolution, false)
        a.onFailed = { msg -> Log.error("audio : $msg") }

        video = v; audio = a
        v.connect()
        a.connect()
    }

    private fun attachTrack(t: VideoTrack) {
        if (t === track) return
        detachTrackOnly()
        track = t
        sink?.let { t.addSink(it) }
    }

    private fun detachTrackOnly() {
        val t = track ?: return
        sink?.let { runCatching { t.removeSink(it) } }
        track = null
    }

    /** La connexion vidéo va être libérée : lâcher sa piste et son canal. */
    private fun detachVideo() {
        detachTrackOnly()
        channel?.let { runCatching { it.unregisterObserver(); it.dispose() } }
        channel = null
        channelReady = false
    }

    // ---- Canal de données ----

    private fun attach(ch: DataChannel) {
        channel?.let { runCatching { it.unregisterObserver(); it.dispose() } }
        channel = ch
        channelReady = false
        ch.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}
            override fun onStateChange() {
                val st = runCatching { ch.state() }.getOrNull()
                scope.launch {
                    if (channel !== ch) return@launch
                    if (st == DataChannel.State.OPEN) channelOpened()
                    if (st == DataChannel.State.CLOSED) Log.info("Canal de données fermé")
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) return
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                val text = String(bytes)
                scope.launch { onChannelMessage(text) }
            }
        })
        // il peut s'ouvrir avant qu'on l'attrape : ne traiter « ouvert » qu'une fois
        if (ch.state() == DataChannel.State.OPEN) channelOpened()
    }

    private fun channelOpened() {
        if (channelReady) return
        channelReady = true
        Log.info("Canal de données ouvert")
        send("r,${settings.resolution}")
        send("s,1")
        if (settings.fps > 0) send("_arg_fps,${settings.fps}")
        if (settings.bitrateKbps > 0) send("vb,${settings.bitrateKbps}")
        gamepads.sender = { send(it) }
        gamepads.reconnect()     // après une reconnexion : rebranche les manettes déjà attribuées
    }

    fun send(text: String) {
        val ch = channel ?: return
        if (!channelReady) return
        runCatching { ch.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false)) }
    }

    // ---- Clavier et souris (texte tapé sur la TV, écran tactile d'une console portable) ----

    /** Un appui sur une touche (keysym X11), avec Maj si besoin. Rien pour un spectateur. */
    fun keyTap(keysym: Int, shift: Boolean = false) {
        if (spectator) return
        if (shift) send("kd,${Keys.SHIFT}")
        send("kd,$keysym"); send("ku,$keysym")
        if (shift) send("ku,${Keys.SHIFT}")
    }

    /** Tape un texte dans le jeu, caractère par caractère. */
    fun typeText(text: String) { for (c in text) keyTap(Keys.keysym(c), Keys.needsShift(c)) }

    /** Souris en coordonnées de l'écran du serveur ; `buttons` = 1 pour le bouton gauche enfoncé. */
    fun mouse(x: Int, y: Int, buttons: Int) { if (!spectator) send("m,$x,$y,$buttons,0") }

    private fun onChannelMessage(text: String) {
        val o = runCatching { JsonConfig.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        when (o["type"]?.jsonPrimitive?.contentOrNull) {
            "ping" -> send("pong," + String.format(Locale.ROOT, "%.3f", System.currentTimeMillis() / 1000.0))
            "system" -> ((o["data"] as? JsonObject)?.get("action") as? JsonPrimitive)?.contentOrNull?.let { Log.info("système : $it") }
        }
    }

    /** La première image est arrivée (appelé par la vue vidéo). */
    fun onFirstFrame() { firstFrame.value = true }

    // ---- Fin ----

    suspend fun quit(vmOff: Boolean) {
        control.quit(vmOff)
        stop()
    }

    private fun closePeers() {
        video?.close(); audio?.close()
        video = null; audio = null
        detachVideo()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        wifiLocks.release()
        mic.stop()
        control.stop()
        gamepads.stop()
        closePeers()
        setSink(null)
        scope.cancel()
    }
}
