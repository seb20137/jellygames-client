package org.jellygames.core.domain

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jellygames.core.api.JsonConfig
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

@Serializable
data class DiscoveredServer(
    @SerialName("Address") val address: String,
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
)

/** Serveurs Jellyfin du réseau local (Jellyfin répond à « Who is JellyfinServer? » sur UDP 7359). */
suspend fun discoverServers(context: Context, timeoutMs: Int = 2500): List<DiscoveredServer> = withContext(Dispatchers.IO) {
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val lock = runCatching { wifi?.createMulticastLock("jellygames-discovery")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
    val found = linkedMapOf<String, DiscoveredServer>()
    try {
        DatagramSocket().use { sock ->
            sock.broadcast = true
            sock.soTimeout = 400
            val msg = "Who is JellyfinServer?".toByteArray()
            sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), 7359))
            val buf = ByteArray(4096)
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                val p = DatagramPacket(buf, buf.size)
                try { sock.receive(p) } catch (_: SocketTimeoutException) { continue }
                runCatching { JsonConfig.decodeFromString<DiscoveredServer>(String(p.data, 0, p.length)) }
                    .getOrNull()?.let { found[it.id ?: it.address] = it }
            }
        }
    } catch (_: Exception) {
        // pas de réseau / diffusion refusée : l'adresse peut toujours être saisie
    } finally {
        runCatching { lock?.release() }
    }
    found.values.toList()
}
