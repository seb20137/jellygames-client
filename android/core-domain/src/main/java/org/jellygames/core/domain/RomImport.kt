package org.jellygames.core.domain

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellygames.core.api.Log
import org.jellygames.core.api.readable
import java.io.InputStream

/**
 * « Importer des jeux rétro (ROM) ».
 * - QR code : un lien d'envoi temporaire créé par le serveur Jellyfin (jeton aléatoire de 256 bits,
 *   15 min sans activité, révoqué en quittant l'écran) ; le téléphone envoie directement au serveur,
 *   en HTTPS si le serveur l'est. La TV n'ouvre aucun port.
 * - Sélecteur de fichiers (clé USB, stockage) quand l'appareil en a un.
 */
class RomImport(private val model: AppModel) {
    data class Item(val id: Int, val name: String, val state: String, val progress: Float? = null,
                    val done: Boolean = false, val failed: Boolean = false)

    val address = MutableStateFlow<String?>(null)
    val items = MutableStateFlow<List<Item>>(emptyList())
    val error = MutableStateFlow<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var nextId = 0

    // ---------------------------------------------------------------- lien d'envoi (via Jellyfin)

    /** Le lien est chiffré (le serveur est en https). */
    val secure = MutableStateFlow(false)
    private var token: String? = null
    private var pollJob: kotlinx.coroutines.Job? = null

    /**
     * Demande au serveur un lien d'envoi temporaire (jeton aléatoire, 15 min sans activité) :
     * le téléphone envoie ses fichiers directement à Jellyfin, au nom du joueur de la TV.
     * La TV n'ouvre aucun port et ne voit pas passer les fichiers.
     */
    fun start() {
        if (pollJob != null) return
        pollJob = scope.launch {
            try {
                val o = kotlinx.serialization.json.Json.parseToJsonElement(model.client.request("POST", "/Games/Me/DropLink"))
                    as kotlinx.serialization.json.JsonObject
                val t = (o["token"] as kotlinx.serialization.json.JsonPrimitive).content
                token = t
                val url = model.client.url("/Games/Drop/$t").toString()
                secure.value = url.startsWith("https://")
                address.value = url
                Log.info("Import de ROM : lien d'envoi créé (${if (secure.value) "https" else "http"})")
                while (true) {
                    kotlinx.coroutines.delay(1500)
                    val st = runCatching { model.client.request("GET", "/Games/Me/DropLink/$t") }.getOrElse {
                        if ((it as? org.jellygames.core.api.ApiException)?.status == 404) {
                            error.value = "Le lien a expiré : quitte cet écran et rouvre-le."
                            address.value = null
                            return@launch
                        }
                        continue
                    }
                    val arr = (kotlinx.serialization.json.Json.parseToJsonElement(st) as kotlinx.serialization.json.JsonObject)["items"]
                        as? kotlinx.serialization.json.JsonArray ?: continue
                    val remote = arr.mapNotNull { e ->
                        val it = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                        fun str(k: String) = (it[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
                        Item(-1000 - (str("id")?.toIntOrNull() ?: 0), str("name") ?: "?", str("state") ?: "",
                            str("progress")?.toFloatOrNull(), str("done") == "true", str("failed") == "true")
                    }
                    val newlyDone = remote.count { it.done } > remoteDone
                    remoteDone = remote.count { it.done }
                    items.value = remote + items.value.filter { it.id >= 0 }
                    if (newlyDone) model.refresh()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = if ((e as? org.jellygames.core.api.ApiException)?.status == 404)
                    "Mets à jour le plugin JellyGames du serveur (0.21 ou plus) pour envoyer des ROM depuis un téléphone."
                else e.readable()
            }
        }
    }
    private var remoteDone = 0

    /** Quitter l'écran : le lien est révoqué tout de suite sur le serveur. */
    fun stop() {
        pollJob?.cancel(); pollJob = null
        val t = token ?: return
        token = null
        address.value = null
        val client = model.client
        CoroutineScope(Dispatchers.IO).launch { runCatching { client.request("DELETE", "/Games/Me/DropLink/$t") } }
    }

    fun dispose() { stop(); scope.cancel() }

    // ---------------------------------------------------------------- relais vers le serveur

    /** Envoie le flux au serveur Jellyfin ; renvoie (ok, message). */
    private suspend fun relay(input: InputStream, length: Long, rawName: String, firstState: String): Pair<Boolean, String> {
        val name = rawName.replace("/", "_")
        val id = withContext(Dispatchers.Main) { add(name, firstState) }
        return try {
            val added = model.client.uploadRom(input, length, name) { sent ->
                val p = if (length > 0) sent.toFloat() / length else null
                scope.launch { mutate(id) { it.copy(state = "Envoi au serveur…", progress = p) } }
            }
            scope.launch {
                mutate(id) { it.copy(state = "✔ Ajouté : $added", done = true, progress = null) }
                model.refresh()
            }
            true to "Ajouté : $added"
        } catch (e: Exception) {
            val msg = e.readable()
            scope.launch { mutate(id) { it.copy(state = "✖ $msg", failed = true, progress = null) } }
            false to msg
        }
    }

    /**
     * Fichiers choisis avec le sélecteur du système (clé USB, stockage de la TV) : envoyés par
     * morceaux avec reprise (un proxy devant Jellyfin peut couper au-delà de ~2 Go).
     */
    fun upload(context: Context, uris: List<Uri>) {
        val cr = context.contentResolver
        scope.launch(Dispatchers.IO) {
            for (uri in uris) {
                var name = "jeu"
                var size = -1L
                runCatching {
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { name = it }
                            if (!c.isNull(1)) size = c.getLong(1)
                        }
                    }
                }
                val id = withContext(Dispatchers.Main) { add(name.replace("/", "_"), "Envoi au serveur…") }
                if (size <= 0) {
                    withContext(Dispatchers.Main) { mutate(id) { it.copy(state = "✖ Fichier illisible", failed = true, progress = null) } }
                    continue
                }
                try {
                    val added = model.client.uploadRomChunked(size, name.replace("/", "_"), open = { off ->
                        val input = cr.openInputStream(uri) ?: throw java.io.IOException("Fichier illisible")
                        var left = off
                        while (left > 0) { val n = input.skip(left); if (n <= 0) throw java.io.EOFException(); left -= n }
                        input
                    }) { sent -> scope.launch { mutate(id) { it.copy(progress = sent.toFloat() / size) } } }
                    withContext(Dispatchers.Main) {
                        mutate(id) { it.copy(state = "✔ Ajouté : $added", done = true, progress = null) }
                        model.refresh()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.readable()
                    withContext(Dispatchers.Main) { mutate(id) { it.copy(state = "✖ $msg", failed = true, progress = null) } }
                }
            }
        }
    }

    private fun add(name: String, state: String): Int {
        val id = nextId++
        items.value = listOf(Item(id, name, state, 0f)) + items.value
        return id
    }

    private fun mutate(id: Int, change: (Item) -> Item) {
        items.value = items.value.map { if (it.id == id) change(it) else it }
    }

    companion object {
        /** QR code noir sur blanc, un pixel par module (agrandir sans lissage). */
        fun qr(text: String): Bitmap {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1))
            val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) -0x1000000 else -0x1 }
            return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
        }

        const val CONSOLES = "NES, Super Nintendo, N64, GameCube, Wii, Game Boy, DS, 3DS, PS1, PS2, PSP, Xbox, Dreamcast…"

    }
}
