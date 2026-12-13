package org.jellygames.core.stream

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import org.jellygames.core.api.Log

/**
 * Wi-Fi tenu éveillé pendant qu'un flux est affiché.
 *
 * Sans verrou, Android laisse la puce Wi-Fi s'endormir entre deux paquets (économie d'énergie) :
 * la latence fait des à-coups de plusieurs dizaines de ms, que le débit automatique du serveur (GCC)
 * prend pour une connexion saturée. Il baisse alors fortement le débit et l'image tourne à la bouillie
 * de gros blocs dès que la scène est détaillée. Les consoles portables (Retroid Pocket) et les
 * téléphones y sont les plus sensibles ; une box branchée en Ethernet n'est pas concernée.
 * Même réglage que Moonlight : basse latence (Android 10+) et haute performance.
 */
internal class WifiLocks(context: Context) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val locks = mutableListOf<WifiManager.WifiLock>()

    @SuppressLint("WakelockTimeout")
    @Suppress("DEPRECATION")
    fun acquire() {
        val wifi = wifi ?: return
        if (locks.isNotEmpty()) return
        val modes = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(WifiManager.WIFI_MODE_FULL_LOW_LATENCY)
            add(WifiManager.WIFI_MODE_FULL_HIGH_PERF)
        }
        for (mode in modes) runCatching {
            wifi.createWifiLock(mode, "JellyGames:stream-$mode").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onSuccess { locks += it }.onFailure { Log.error("Wi-Fi lock $mode : ${it.message}") }
        if (locks.isNotEmpty()) Log.info("Wi-Fi : verrou basse latence pris (${locks.size})")
    }

    fun release() {
        locks.forEach { runCatching { if (it.isHeld) it.release() } }
        locks.clear()
    }
}
