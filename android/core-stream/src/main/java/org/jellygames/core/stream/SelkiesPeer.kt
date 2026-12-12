package org.jellygames.core.stream

import android.os.Handler
import android.os.Looper
import android.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.jellygames.core.api.Http
import org.jellygames.core.api.JsonConfig
import org.jellygames.core.api.Log
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Une connexion Selkies : un WebSocket de signalisation + une PeerConnection.
 * Selkies en ouvre deux : peer 1 (vidéo + canal de données) et peer 3 (audio).
 * Tout l'état est tenu sur le fil principal.
 */
class SelkiesPeer(
    val peerId: Int,
    private val signallingUrl: String,
    private val iceServers: List<PeerConnection.IceServer>,
    private val factory: PeerConnectionFactory,
    private val resolution: String,
    private val stats: Boolean,
) {
    var onVideoTrack: ((VideoTrack) -> Unit)? = null
    var onDataChannel: ((DataChannel) -> Unit)? = null
    var onState: ((String) -> Unit)? = null
    var onFailed: ((String) -> Unit)? = null
    var onSlotTaken: (() -> Unit)? = null
    var onRegistered: (() -> Unit)? = null
    var onConnected: (() -> Unit)? = null
    /** Juste avant de libérer la PeerConnection : lâcher sa piste vidéo et son canal de données. */
    var onWillClose: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var pc: PeerConnection? = null
    private var closed = false
    private var retries = 0
    private var failingSince = 0L
    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteSet = false
    private var gotHello = false
    private val reconnect = Runnable { connect() }
    private val statsTick = object : Runnable {
        override fun run() { logStats(); main.postDelayed(this, 3000) }
    }

    private fun log(s: String) = Log.info("[peer $peerId] $s")

    // ---- Signalisation ----

    fun connect() {
        if (closed) return
        main.removeCallbacks(reconnect)
        remoteSet = false
        gotHello = false
        pendingIce.clear()
        closePc()
        makePeerConnection()
        log("WebSocket $signallingUrl")
        val client = Http.client.newBuilder().readTimeout(0, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
        lateinit var socket: WebSocket
        socket = client.newWebSocket(Request.Builder().url(signallingUrl).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = main.post { if (ws === socket) handle(text) }.let {}
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                main.post { if (ws === socket) closedBy(code, reason) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                main.post { if (ws === socket) failed("${t.message ?: t.javaClass.simpleName}${response?.let { " (HTTP ${it.code})" } ?: ""}") }
            }
        })
        ws = socket
        val meta = """{"res":"$resolution","scale":1}"""
        send("HELLO $peerId ${Base64.encodeToString(meta.toByteArray(), Base64.NO_WRAP)}")
    }

    private fun send(text: String) { ws?.send(text) }

    private fun closedBy(code: Int, reason: String) {
        if (closed) return
        log("WebSocket fermé (code $code $reason)")
        ws = null
        // Selkies refuse un 2e écran sur la même place (« invalid peer uid ») : la connexion
        // s'ouvre puis se ferme proprement avant le HELLO (le relais remplace 1002 par 1000).
        if (!gotHello && (code == 1002 || code == 1000 || reason.contains("uid"))) slotTaken()
        else retry("connexion fermée ($code)")
    }

    private fun failed(reason: String) {
        if (closed) return
        log("WebSocket en échec : $reason")
        ws = null
        retry(reason)
    }

    /** La place de joueur est prise par un autre écran : on le signale et on réessaie toutes les 5 s. */
    private fun slotTaken() {
        onSlotTaken?.invoke()
        closePc()
        failingSince = 0L
        main.postDelayed(reconnect, 5000)
    }

    /** Le serveur de stream d'une nouvelle partie peut mettre un moment à écouter : on réessaie 3 min. */
    private fun retry(reason: String) {
        if (closed) return
        ws?.cancel(); ws = null
        retries++
        val now = System.currentTimeMillis()
        if (failingSince == 0L) failingSince = now
        if (now - failingSince > 180_000) {
            onFailed?.invoke("Connexion au stream impossible ($reason)")
            return
        }
        onState?.invoke(if (retries < 4) "Démarrage du stream…" else "Reconnexion au stream…")
        closePc()
        val delay = minOf(5000L, 1500L + retries * 500L)
        main.postDelayed(reconnect, delay)
    }

    private fun handle(text: String) {
        if (text == "HELLO") {
            gotHello = true; retries = 0; failingSince = 0L
            log("enregistré")
            onRegistered?.invoke()
            onState?.invoke("En attente du flux…")
            return
        }
        if (text.startsWith("ERROR")) { log("erreur serveur : $text"); onState?.invoke(text); return }
        val obj = runCatching { JsonConfig.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (obj == null) { log("message inconnu : ${text.take(120)}"); return }
        val sdp = obj["sdp"] as? JsonObject
        val ice = obj["ice"] as? JsonObject
        if (sdp != null) {
            val type = (sdp["type"] as? JsonPrimitive)?.contentOrNull
            val body = (sdp["sdp"] as? JsonPrimitive)?.contentOrNull ?: return
            if (type != "offer") { log("SDP non-offre ignoré"); return }
            onOffer(body)
        } else if (ice != null) {
            val cand = (ice["candidate"] as? JsonPrimitive)?.contentOrNull ?: return
            val idx = (ice["sdpMLineIndex"] as? JsonPrimitive)?.intOrNull ?: 0
            val mid = (ice["sdpMid"] as? JsonPrimitive)?.contentOrNull ?: ""
            val c = IceCandidate(mid, idx, cand)
            if (remoteSet) pc?.addIceCandidate(c) else pendingIce += c
        }
    }

    // ---- WebRTC ----

    private fun makePeerConnection() {
        val cfg = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        pc = factory.createPeerConnection(cfg, observer)
    }

    private fun onOffer(sdp: String) {
        val pc = pc ?: return
        log("offre reçue")
        pc.setRemoteDescription(object : Sdp() {
            override fun onSetSuccess() = main.post {
                if (this@SelkiesPeer.pc !== pc) return@post
                remoteSet = true
                pendingIce.forEach { pc.addIceCandidate(it) }
                pendingIce.clear()
                pc.createAnswer(object : Sdp() {
                    override fun onCreateSuccess(answer: SessionDescription) = main.post {
                        if (this@SelkiesPeer.pc !== pc) return@post
                        val munged = SessionDescription(SessionDescription.Type.ANSWER, mungeAnswer(answer.description))
                        pc.setLocalDescription(object : Sdp() {
                            override fun onSetSuccess() = main.post {
                                val msg = buildJsonObject {
                                    putJsonObject("sdp") { put("type", "answer"); put("sdp", munged.description) }
                                }
                                send(msg.toString())
                                log("réponse envoyée")
                            }.let {}
                            override fun onSetFailure(error: String) = log("setLocal : $error")
                        }, munged)
                    }.let {}
                    override fun onCreateFailure(error: String) = log("answer : $error")
                }, MediaConstraints())
            }.let {}
            override fun onSetFailure(error: String) = log("setRemote : $error")
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(s: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            log("ICE état $state")
            main.post {
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                        onState?.invoke("Connecté")
                        onConnected?.invoke()
                        if (stats) { main.removeCallbacks(statsTick); main.postDelayed(statsTick, 3000) }
                    }
                    PeerConnection.IceConnectionState.FAILED -> retry("ICE en échec")
                    PeerConnection.IceConnectionState.DISCONNECTED -> onState?.invoke("Connexion instable…")
                    else -> {}
                }
            }
        }
        override fun onIceConnectionReceivingChange(b: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
        override fun onIceCandidate(c: IceCandidate) {
            val msg = buildJsonObject {
                putJsonObject("ice") {
                    put("candidate", c.sdp)
                    put("sdpMid", c.sdpMid)
                    put("sdpMLineIndex", c.sdpMLineIndex)
                }
            }
            main.post { send(msg.toString()) }
        }
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
        override fun onAddStream(s: MediaStream) {}
        override fun onRemoveStream(s: MediaStream) {}
        override fun onDataChannel(dc: DataChannel) {
            log("canal de données « ${dc.label()} »")
            main.post { onDataChannel?.invoke(dc) }
        }
        override fun onRenegotiationNeeded() {}
        override fun onTrack(transceiver: RtpTransceiver) {
            val track = transceiver.receiver.track()
            if (track is VideoTrack) {
                log("piste vidéo reçue")
                main.post { onVideoTrack?.invoke(track) }
            } else if (track != null) log("piste audio reçue")
        }
    }

    // ---- Statistiques (diagnostic) ----

    private fun logStats() {
        val pc = pc ?: return
        pc.getStats { report ->
            val all = report.statsMap
            for (s in all.values) {
                val v = s.members
                when (s.type) {
                    "candidate-pair" -> {
                        if (v["nominated"] != true || v["state"] != "succeeded") continue
                        val rtt = ((v["currentRoundTripTime"] as? Number)?.toDouble() ?: -1.0) * 1000
                        fun ctype(key: String): String {
                            val c = all[v[key] as? String]?.members ?: return "?"
                            return "${c["candidateType"] ?: "?"} ${c["address"] ?: c["ip"] ?: ""}"
                        }
                        log(String.format(Locale.ROOT, "réseau : aller-retour %.0f ms, local %s ⇄ serveur %s",
                            rtt, ctype("localCandidateId"), ctype("remoteCandidateId")))
                    }
                    "inbound-rtp" -> {
                        fun n(k: String) = v[k]?.toString() ?: "-"
                        fun d(k: String) = (v[k] as? Number)?.toDouble() ?: 0.0
                        if (v["kind"] == "video") {
                            log("vidéo : reçues ${n("framesReceived")} décodées ${n("framesDecoded")} perdues ${n("framesDropped")} " +
                                "${n("frameWidth")}x${n("frameHeight")} ${n("framesPerSecond")} i/s, octets ${n("bytesReceived")}, " +
                                "décodeur ${n("decoderImplementation")}, PLI ${n("pliCount")} NACK ${n("nackCount")}")
                            val jbn = d("jitterBufferEmittedCount"); val fd = d("framesDecoded")
                            log(String.format(Locale.ROOT, "latence : tampon de gigue %.0f ms, décodage %.1f ms par image",
                                if (jbn > 0) d("jitterBufferDelay") / jbn * 1000 else -1.0,
                                if (fd > 0) d("totalDecodeTime") / fd * 1000 else -1.0))
                        } else {
                            log("audio : octets ${n("bytesReceived")}, paquets ${n("packetsReceived")}")
                        }
                    }
                }
            }
        }
    }

    private fun closePc() {
        main.removeCallbacks(statsTick)
        pc?.let {
            onWillClose?.invoke()
            runCatching { it.dispose() }
        }
        pc = null
    }

    fun close() {
        closed = true
        main.removeCallbacks(reconnect)
        ws?.close(1001, null); ws = null
        closePc()
    }

    private open class Sdp : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String) {}
        override fun onSetFailure(error: String) {}
    }

    companion object {
        private val idr = Regex("sps-pps-idr-in-keyframe=\\d+")
        private val stereo = Regex("stereo=\\d+")
        private val minptime = Regex("minptime=\\d+")

        /** Mêmes retouches de SDP que le client web de Selkies (webrtc.js). */
        fun mungeAnswer(sdp: String): String {
            var s = sdp
            if (!s.contains("sps-pps-idr-in-keyframe=1") && s.contains("packetization-mode=")) {
                s = if (idr.containsMatchIn(s)) s.replace(idr, "sps-pps-idr-in-keyframe=1")
                else s.replace("packetization-mode=", "sps-pps-idr-in-keyframe=1;packetization-mode=")
            }
            if (!s.contains("multiopus") && s.contains("useinbandfec=")) {
                if (!s.contains("stereo=1")) {
                    s = if (stereo.containsMatchIn(s)) s.replace(stereo, "stereo=1")
                    else s.replace("useinbandfec=", "stereo=1;useinbandfec=")
                }
                if (!s.contains("minptime=10")) {
                    s = if (minptime.containsMatchIn(s)) s.replace(minptime, "minptime=10")
                    else s.replace("useinbandfec=", "minptime=10;useinbandfec=")
                }
            }
            return s
        }
    }
}
