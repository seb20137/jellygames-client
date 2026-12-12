package org.jellygames.core.stream

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.jellygames.core.api.Http
import org.jellygames.core.api.Log
import kotlin.math.abs

/**
 * Micro ouvert du salon (comme le web) : PCM 16 bits mono à 24 kHz, par paquets de 20 ms, sur la
 * WebSocket `__jg/mic` ; la session le mélange au son de la partie pour les autres. La permission
 * RECORD_AUDIO est demandée par l'écran avant [start]. Reconnexion automatique tant qu'il est ouvert.
 */
class LiveMic(private val wsUrl: String) {
    val on = MutableStateFlow(false)
    /** Niveau 0..1 (pour l'indicateur). */
    val level = MutableStateFlow(0f)

    @Volatile private var thread: Thread? = null
    @Volatile private var ws: WebSocket? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (thread != null) return
        on.value = true
        thread = Thread({ run() }, "jg-mic").also { it.start() }
    }

    fun stop() {
        on.value = false
        thread?.interrupt(); thread = null
        ws?.close(1000, null); ws = null
        level.value = 0f
    }

    private fun connect() {
        ws = Http.client.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.info("micro : ${response?.code ?: t.message}"); if (ws === webSocket) ws = null
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (ws === webSocket) ws = null }
        })
    }

    @SuppressLint("MissingPermission")
    private fun run() {
        // 24 kHz directement ; sinon 48 kHz divisé par deux
        var rate = 24000
        var min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) { rate = 48000; min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) }
        val rec = runCatching {
            // VOICE_COMMUNICATION : annulation d'écho (le son du jeu sort du même appareil)
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate / 10 * 2))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { Log.error("micro indisponible"); rec?.release(); on.value = false; thread = null; return }
        val step = rate / 24000
        val inBuf = ShortArray(480 * step)
        val out = java.nio.ByteBuffer.allocate(960).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var lastTry = 0L
        try {
            rec.startRecording()
            Log.info("micro ouvert ($rate Hz)")
            while (!Thread.currentThread().isInterrupted && on.value) {
                var n = 0
                while (n < inBuf.size) { val r = rec.read(inBuf, n, inBuf.size - n); if (r <= 0) break; n += r }
                if (n < inBuf.size) continue
                out.clear()
                var peak = 0
                for (i in 0 until 480) {
                    val v = if (step == 1) inBuf[i].toInt() else (inBuf[2 * i] + inBuf[2 * i + 1]) / 2
                    peak = maxOf(peak, abs(v)); out.putShort(v.toShort())
                }
                level.value = level.value * 0.8f + (peak / 32768f) * 0.2f
                val w = ws
                if (w == null) {
                    val now = System.currentTimeMillis()
                    if (now - lastTry > 3000) { lastTry = now; connect() }
                } else if (w.queueSize() < 96_000) w.send(out.array().toByteString(0, 960))
            }
        } catch (_: Exception) {
        } finally {
            runCatching { rec.stop() }; rec.release()
            ws?.close(1000, null); ws = null
            Log.info("micro fermé")
        }
    }
}
