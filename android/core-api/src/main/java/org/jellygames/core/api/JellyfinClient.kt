package org.jellygames.core.api

import android.os.Build
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.io.InputStream

/** Client HTTP pour Jellyfin et les routes du plugin JellyGames (/Games/…). */
class JellyfinClient(
    val baseUrl: HttpUrl,
    @Volatile var token: String?,
    private val deviceId: String,
    private val appVersion: String,
    private val clientName: String = "JellyGames",
) {
    private val jsonType = "application/json".toMediaType()

    private val authHeader: String
        get() {
            val device = (Build.MODEL ?: "Android TV").replace("\"", "")
            var h = "MediaBrowser Client=\"$clientName\", Device=\"$device\", DeviceId=\"$deviceId\", Version=\"$appVersion\""
            token?.let { h += ", Token=\"$it\"" }
            return h
        }

    fun url(path: String, vararg query: Pair<String, String>): HttpUrl {
        val b = baseUrl.newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    /** Requête authentifiée ; lève ApiException si le statut n'est pas 2xx. Renvoie le corps. */
    suspend fun request(method: String, path: String, vararg query: Pair<String, String>, json: JsonElement? = null): String {
        val body = when {
            json != null -> json.toString().toRequestBody(jsonType)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val req = Request.Builder().url(url(path, *query))
            .header("Authorization", authHeader)
            .header("Accept", "application/json")
            .method(method, body)
            .build()
        Http.client.newCall(req).awaitText().let { resp ->
            val text = resp.body
            if (!resp.isSuccessful) {
                var msg = decodeErrorText(text)
                if (resp.code == 401) msg = "Session expirée : reconnecte-toi."
                if (resp.code == 404 && path.trimStart('/').startsWith("Games/") && (msg.isEmpty() || msg.startsWith("<")))
                    msg = "Le plugin JellyGames n'est pas installé sur ce serveur."
                Log.error("$method $path -> ${resp.code} $msg")
                throw ApiException(resp.code, msg)
            }
            return text
        }
    }

    private inline fun <reified T> decode(text: String): T = try {
        JsonConfig.decodeFromString<T>(text)
    } catch (e: Exception) {
        Log.error("Décodage ${T::class.simpleName} : ${e.message}")
        throw e
    }

    // ---- Connexion ----

    suspend fun publicInfo(): String {
        val o = JsonConfig.parseToJsonElement(request("GET", "/System/Info/Public")).jsonObject
        return o["ServerName"]?.jsonPrimitive?.contentOrNull ?: "Jellyfin"
    }

    suspend fun login(username: String, password: String): AuthResult =
        decode(request("POST", "/Users/AuthenticateByName", json = buildJsonObject {
            put("Username", username); put("Pw", password)
        }))

    suspend fun quickConnectInitiate(): QuickConnectState = decode(request("POST", "/QuickConnect/Initiate"))
    suspend fun quickConnectState(secret: String): QuickConnectState =
        decode(request("GET", "/QuickConnect/Connect", "secret" to secret))
    suspend fun quickConnectAuthenticate(secret: String): AuthResult =
        decode(request("POST", "/Users/AuthenticateWithQuickConnect", json = buildJsonObject { put("Secret", secret) }))

    suspend fun logout() { runCatching { request("POST", "/Sessions/Logout") } }

    // ---- Jeux ----

    suspend fun library(): LibraryResponse = decode(request("GET", "/Games/Library"))

    /** Jeux qui peuvent démarrer maintenant : { id: null | "raison" }. */
    suspend fun availability(): Map<String, String?> {
        val o = JsonConfig.parseToJsonElement(request("GET", "/Games/Availability")) as? JsonObject ?: return emptyMap()
        return o.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull }
    }

    fun artUrl(game: Game, kind: String): String? {
        game.artVersion(kind)?.let { return url("/Games/Art/${game.id}/$kind", "v" to it).toString() }
        if (kind == "cover" && game.hasCover == true) return url("/Games/Cover/${game.id}").toString()
        return null
    }

    /** Image de fond : background, sinon cover. */
    fun backdropUrl(game: Game) = artUrl(game, "background") ?: artUrl(game, "cover")
    /** Affiche 16:9 des rayons : cover, sinon background. */
    fun posterUrl(game: Game) = artUrl(game, "cover") ?: artUrl(game, "background")
    val logoUrl: String get() = url("/Games/Logo").toString()

    suspend fun prepare(game: Game) { runCatching { request("POST", "/Games/${game.id}/Prepare") } }

    /** Lance ou reprend une partie. `pad` : xbox, playstation, nintendo, nintendo_labels ou keyboard. */
    suspend fun play(gameId: String, pad: String? = null): GameSession =
        decode(if (pad != null) request("POST", "/Games/$gameId/Play", "pad" to pad) else request("POST", "/Games/$gameId/Play"))

    suspend fun me(): Me? = runCatching { decode<Me>(request("GET", "/Games/Me")) }.getOrNull()

    /** Ouvre Steam (Big Picture) sur un compte, sans lancer de jeu : une session comme Play. */
    suspend fun steamOpen(acc: String): GameSession = decode(request("POST", "/Games/Steam/Accounts/$acc/Open"))

    suspend fun currentSession(): GameSession? {
        val t = request("GET", "/Games/Session").trim()
        if (t.isEmpty() || t == "null") return null
        return decode(t)
    }

    suspend fun stopSession() { runCatching { request("DELETE", "/Games/Session") } }

    suspend fun setup(path: String): GameSession = decode(request("POST", path))

    suspend fun live(): List<LiveGame> = decode(request("GET", "/Games/Live"))

    suspend fun watch(liveId: String, role: String, pad: String? = null): WatchResult {
        val t = (if (pad != null) request("POST", "/Games/Live/$liveId/Watch", "role" to role, "pad" to pad)
        else request("POST", "/Games/Live/$liveId/Watch", "role" to role)).trim()
        if (t.isEmpty()) return WatchResult(state = "pending")
        return decode(t)
    }

    // ---- Ajouter ----

    suspend fun steamAccounts(): SteamAccounts? =
        runCatching { decode<SteamAccounts>(request("GET", "/Games/Steam/Accounts")) }.getOrNull()

    suspend fun canUseCatalog(): Boolean = runCatching { request("GET", "/Games/Catalog") }.isSuccess

    suspend fun steamGames(acc: String): SteamLibrary = decode(request("GET", "/Games/Steam/Accounts/$acc/Games"))

    suspend fun steamInstall(acc: String, appids: List<String>, share: Boolean) {
        request("POST", "/Games/Steam/Accounts/$acc/Install", json = buildJsonObject {
            putJsonArray("appids") { appids.forEach { add(it) } }
            put("share", share)
        })
    }

    suspend fun steamShare(acc: String, gameId: String, share: Boolean) {
        request("POST", "/Games/Steam/Accounts/$acc/Share", json = buildJsonObject {
            put("game_id", gameId); put("share", share)
        })
    }

    suspend fun steamCancel(acc: String, appid: String) {
        request("POST", "/Games/Steam/Accounts/$acc/Cancel", "appid" to appid)
    }

    /**
     * Envoie une ROM au serveur, en flux continu (rien n'est stocké sur la TV), sans délai
     * d'expiration. Renvoie « Nom (console) » si le serveur le donne.
     */
    suspend fun uploadRom(input: InputStream, length: Long, name: String, progress: (Long) -> Unit): String {
        val body = object : RequestBody() {
            override fun contentType(): MediaType = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                input.source().use { src ->
                    var sent = 0L
                    val buf = okio.Buffer()
                    while (true) {
                        val n = src.read(buf, 256 * 1024)
                        if (n < 0) break
                        sink.write(buf, n)
                        sent += n
                        progress(sent)
                        if (length in 1..sent) break
                    }
                }
            }
        }
        val req = Request.Builder()
            .url(url("/Games/Me/Upload", "emulator" to "auto", "filename" to name))
            .header("Authorization", authHeader)
            .put(body).build()
        Http.uploads.newCall(req).awaitText().let { resp ->
            val text = resp.body
            if (!resp.isSuccessful) {
                val msg = decodeErrorText(text)
                Log.error("Envoi de $name -> ${resp.code} $msg")
                throw ApiException(resp.code, msg)
            }
            return runCatching {
                val o = JsonConfig.parseToJsonElement(text).jsonObject
                val n = o.str("name") ?: (o["game"] as? JsonObject)?.str("name")
                val sys = o.str("system") ?: o.str("platform")
                n?.let { if (sys != null) "$it ($sys)" else it }
            }.getOrNull() ?: name
        }
    }

    /**
     * Envoi par morceaux avec reprise (plugin 0.21.4+) : un proxy devant Jellyfin peut couper les
     * requêtes de plus de ~2 Go. `open(offset)` rend le fichier lu à partir de `offset`.
     * Ancien serveur (pas de route Start) : envoi en un seul bloc.
     */
    suspend fun uploadRomChunked(size: Long, name: String, open: (Long) -> InputStream, progress: (Long) -> Unit): String {
        val start = try {
            JsonConfig.parseToJsonElement(request("POST", "/Games/Me/Upload/Start", "emulator" to "auto", "filename" to name,
                "size" to size.toString())).jsonObject
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405) return open(0).use { uploadRom(it, size, name, progress) }
            throw uploadError(e)
        }
        val id = start.str("id") ?: throw ApiException(500, "Réponse inattendue du serveur.")
        val chunk = (start["chunk"] as? JsonPrimitive)?.content?.toLongOrNull() ?: (64L shl 20)
        var received = (start["received"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        var failures = 0
        while (received < size) {
            val len = minOf(chunk, size - received)
            val base = received
            try {
                val body = object : RequestBody() {
                    override fun contentType(): MediaType = "application/octet-stream".toMediaType()
                    override fun contentLength() = len
                    override fun isOneShot() = true
                    override fun writeTo(sink: BufferedSink) {
                        open(base).source().use { src ->
                            var sent = 0L
                            val buf = okio.Buffer()
                            while (sent < len) {
                                val n = src.read(buf, minOf(256L * 1024, len - sent))
                                if (n < 0) throw java.io.EOFException("Fichier plus court que prévu")
                                sink.write(buf, n)
                                sent += n
                                progress(base + sent)
                            }
                        }
                    }
                }
                val req = Request.Builder().url(url("/Games/Me/Upload/$id", "offset" to base.toString()))
                    .header("Authorization", authHeader).put(body).build()
                val r = Http.uploads.newCall(req).awaitText()
                val o = runCatching { JsonConfig.parseToJsonElement(r.body).jsonObject }.getOrNull()
                val got = (o?.get("received") as? JsonPrimitive)?.content?.toLongOrNull()
                when {
                    r.isSuccessful -> { received = got ?: (base + len); failures = 0 }
                    r.code == 409 && got != null -> received = got           // le serveur n'est pas à cet offset
                    else -> throw uploadError(ApiException(r.code, decodeErrorText(r.body)))
                }
            } catch (e: java.io.IOException) {
                if (++failures > 6) throw ApiException(0, "Envoi interrompu : connexion au serveur perdue.")
                kotlinx.coroutines.delay(2000L * failures)
                val st = runCatching { JsonConfig.parseToJsonElement(request("GET", "/Games/Me/Upload/$id")).jsonObject }.getOrNull()
                (st?.get("received") as? JsonPrimitive)?.content?.toLongOrNull()?.let { received = it }
            }
        }
        val text = try { request("POST", "/Games/Me/Upload/$id/Finish") } catch (e: ApiException) { throw uploadError(e) }
        return runCatching {
            val o = JsonConfig.parseToJsonElement(text).jsonObject
            val n = o.str("name") ?: (o["game"] as? JsonObject)?.str("name")
            val sys = o.str("system") ?: o.str("platform")
            n?.let { if (sys != null) "$it ($sys)" else it }
        }.getOrNull() ?: name
    }

    suspend fun cancelUpload(id: String) { runCatching { request("DELETE", "/Games/Me/Upload/$id") } }

    private fun uploadError(e: ApiException): ApiException = when {
        e.status == 413 || e.text.trimStart().startsWith("<") -> ApiException(e.status, "Fichier trop gros pour le proxy devant Jellyfin.")
        e.status == 507 -> ApiException(507, e.text.ifEmpty { "Pas assez de place sur le serveur." })
        e.status == 404 -> ApiException(404, "Envoi expiré : recommence.")
        else -> e
    }

    /** Adresse complète du stream (l'URL renvoyée peut être relative). */
    fun streamUrl(raw: String?): HttpUrl? {
        if (raw.isNullOrEmpty()) return null
        return raw.toHttpUrlOrNull() ?: baseUrl.resolve(raw)
    }

    companion object {
        /** Les erreurs arrivent en chaîne JSON ("Tu n'as pas accès…") ou en {message|detail|title}. */
        fun decodeErrorText(text: String): String {
            val t = text.trim()
            runCatching {
                when (val e = JsonConfig.parseToJsonElement(t)) {
                    is JsonPrimitive -> if (e.isString) return e.content
                    is JsonObject -> for (k in listOf("message", "Message", "detail", "error", "title")) e.str(k)?.let { return it }
                    is JsonArray -> {}
                    else -> {}
                }
            }
            return if (t.length > 300) "" else t
        }

        /** Adresse saisie → URL de base (ajoute http://, retire les / finaux). */
        fun parseServer(input: String): HttpUrl? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "http://$s"
            s = s.trimEnd('/')
            return s.toHttpUrlOrNull()
        }
    }
}

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
