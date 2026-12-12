package org.jellygames.core.stream

import android.content.Context
import android.media.AudioAttributes
import org.jellygames.core.api.Log
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * libwebrtc, créé une seule fois (à la première partie) et gardé ensuite.
 * Décodage vidéo matériel (MediaCodec) en priorité, logiciel en secours ; audio en lecture seule.
 */
object WebRtc {
    @Volatile private var factory: PeerConnectionFactory? = null
    val egl: EglBase by lazy { EglBase.create() }

    fun factory(context: Context): PeerConnectionFactory = factory ?: synchronized(this) {
        factory ?: create(context.applicationContext).also { factory = it }
    }

    private fun create(ctx: Context): PeerConnectionFactory {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(ctx)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        // Pas de micro : lecture seule, sans traitement de la voix. Sortie « jeu » en stéréo.
        val adm = JavaAudioDeviceModule.builder(ctx)
            .setUseHardwareAcousticEchoCanceler(false)
            .setUseHardwareNoiseSuppressor(false)
            .setUseStereoOutput(true)
            .setUseLowLatency(true)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(msg: String) = Log.error("audio : $msg")
                override fun onWebRtcAudioTrackStartError(code: JavaAudioDeviceModule.AudioTrackStartErrorCode, msg: String) =
                    Log.error("audio : $msg")
                override fun onWebRtcAudioTrackError(msg: String) = Log.error("audio : $msg")
            })
            .createAudioDeviceModule()
        val f = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .setVideoEncoderFactory(SoftwareVideoEncoderFactory())
            .createPeerConnectionFactory()
        Log.info("WebRTC prêt")
        return f
    }
}
