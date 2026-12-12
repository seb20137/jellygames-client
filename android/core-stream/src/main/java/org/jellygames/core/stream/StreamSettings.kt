package org.jellygames.core.stream

import org.jellygames.core.api.Prefs

/** Réglages de départ du stream. Full : 1080p60 débit auto ; Lite : 720p60 à 6 Mbit/s. */
data class StreamSettings(
    val resolution: String,
    val fps: Int,
    /** 0 = automatique (on n'envoie pas vb). */
    val bitrateKbps: Int,
    /** Statistiques WebRTC dans le journal toutes les 3 s (diagnostic). */
    val stats: Boolean,
) {
    companion object {
        data class Defaults(val resolution: String, val fps: Int, val bitrateKbps: Int, val stats: Boolean)
        val FULL = Defaults("1920x1080", 60, 0, true)
        val LITE = Defaults("1280x720", 60, 6000, false)

        fun from(prefs: Prefs, d: Defaults) = StreamSettings(
            resolution = prefs.resolution(d.resolution),
            fps = prefs.fps(d.fps),
            bitrateKbps = prefs.bitrate(d.bitrateKbps),
            stats = prefs.getBool("stats", d.stats),
        )
    }
}
