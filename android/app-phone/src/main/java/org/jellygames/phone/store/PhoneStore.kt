package org.jellygames.phone.store

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.jellygames.core.api.JellyfinClient
import org.jellygames.core.api.JsonConfig
import org.jellygames.core.api.Log
import org.jellygames.phone.touch.Consoles
import org.jellygames.phone.touch.TouchLayout
import java.io.File

/** Qualité de départ du stream (le menu en jeu peut ensuite la changer). bitrate 0 = auto. */
@Serializable
data class Quality(val resolution: String, val fps: Int, val bitrate: Int) {
    companion object {
        val WIFI = Quality("1920x1080", 60, 0)
        val MOBILE = Quality("1280x720", 30, 4000)
        val RESOLUTIONS = listOf("1280x720" to "720p", "1600x900" to "900p", "1920x1080" to "1080p", "2560x1440" to "1440p")
        val FPS = listOf(30, 60)
        val BITRATES = listOf(0, 2000, 4000, 6000, 10000, 15000, 25000)
        fun resLabel(r: String) = RESOLUTIONS.firstOrNull { it.first == r }?.second ?: r
        fun brLabel(b: Int) = if (b == 0) "Auto" else "${b / 1000} Mb/s"
    }
}

/**
 * Ce que l'app téléphone retient pour une personne, en plus de son compte (core : serveur, jeton,
 * correspondance des manettes Bluetooth) : manette préférée, qualité, contrôles tactiles.
 */
@Serializable
data class PhoneProfile(
    /** xbox, playstation ou nintendo : libellés des boutons tactiles et manette annoncée au serveur. */
    val padType: String = "xbox",
    val wifi: Quality = Quality.WIFI,
    val mobile: Quality = Quality.MOBILE,
    /** Prévenir avant de jouer hors Wi-Fi. */
    val warnMobile: Boolean = true,
    val haptics: Boolean = true,
    /** Masquer les contrôles tactiles quand une manette est branchée. */
    val autoHide: Boolean = true,
    /** Opacité, taille et stick des nouvelles dispositions. */
    val opacity: Float = 0.55f,
    val scale: Float = 1f,
    val floatingStick: Boolean = false,
    /** Accueil : logos des consoles en titre des rayons, noms des jeux sous les affiches. */
    val homeLogos: Boolean = true,
    val homeNames: Boolean = true,
    /** Micro ouvert du salon, rouvert tout seul à la partie suivante. */
    val liveMic: Boolean = false,
    /** Dispositions : par console (« n64 ») et par jeu (« game:<id> », prioritaire). */
    val layouts: Map<String, TouchLayout> = emptyMap(),
    /** Dernière modification (ms) : la plus récente gagne lors de la synchronisation. */
    val updatedAt: Long = 0,
)

/** Fichier JSON local (un objet par profil) et synchronisation avec Jellyfin. */
class PhoneStore(context: Context) {
    private val file = File(context.filesDir, "phone-profiles.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ser = MapSerializer(String.serializer(), PhoneProfile.serializer())
    private var all: Map<String, PhoneProfile> = load()
    private var syncJob: Job? = null

    /** Le profil de la personne connectée. */
    val current = MutableStateFlow(PhoneProfile())
    var currentKey: String? = null
        private set
    private var client: JellyfinClient? = null
    private var userId: String? = null
    val syncState = MutableStateFlow<String?>(null)

    private fun load(): Map<String, PhoneProfile> = runCatching {
        if (file.exists()) JsonConfig.decodeFromString(ser, file.readText()) else emptyMap()
    }.getOrElse { Log.error("Profils du téléphone illisibles : ${it.message}"); emptyMap() }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(JsonConfig.encodeToString(ser, all))
            tmp.renameTo(file)
        }.onFailure { Log.error("Profils du téléphone : ${it.message}") }
    }

    /** Une personne devient active : ses réglages, puis ceux du serveur s'ils sont plus récents. */
    fun activate(key: String, client: JellyfinClient, userId: String) {
        currentKey = key
        this.client = client
        this.userId = userId
        current.value = all[key] ?: PhoneProfile()
        scope.launch { pull() }
    }

    fun forget(key: String) {
        all = all - key
        save()
    }

    fun update(change: (PhoneProfile) -> PhoneProfile) {
        val key = currentKey ?: return
        val next = change(current.value).copy(updatedAt = System.currentTimeMillis())
        current.value = next
        all = all + (key to next)
        save()
        schedulePush()
    }

    // ------------------------------------------------------------------ dispositions

    /** La disposition à utiliser : celle du jeu, sinon celle de la console, sinon la disposition par défaut. */
    fun layoutFor(console: String, gameId: String?): TouchLayout {
        val p = current.value
        val saved = gameId?.let { p.layouts["game:$it"] } ?: p.layouts[console]
        return saved?.let { Consoles.complete(it) } ?: defaultLayout(console)
    }

    fun hasGameLayout(gameId: String?) = gameId != null && current.value.layouts.containsKey("game:$gameId")

    fun defaultLayout(console: String): TouchLayout {
        val p = current.value
        return Consoles.default(console).copy(opacity = p.opacity, scale = p.scale, floatingStick = p.floatingStick)
    }

    fun saveLayout(l: TouchLayout, gameId: String?) = update { p ->
        val key = gameId?.let { "game:$it" } ?: l.console
        p.copy(layouts = p.layouts + (key to l))
    }

    fun resetLayout(console: String, gameId: String?) = update { p ->
        p.copy(layouts = p.layouts - (gameId?.let { "game:$it" } ?: console))
    }

    // ------------------------------------------------------------------ synchronisation

    /*
     * Les réglages voyagent dans les « préférences d'affichage » de Jellyfin (CustomPrefs, par
     * utilisateur et par client) : rien à ajouter au plugin, et seul le compte y a accès.
     * Route : /DisplayPreferences/jellygames-phone?userId=…&client=jellygames-phone
     */

    private fun schedulePush() {
        syncJob?.cancel()
        syncJob = scope.launch { delay(2500); push() }
    }

    private suspend fun prefsPath(): Pair<String, Array<Pair<String, String>>>? {
        val uid = userId?.takeIf { it.isNotEmpty() } ?: return null
        return "/DisplayPreferences/$PREFS_ID" to arrayOf("userId" to uid, "client" to CLIENT)
    }

    private suspend fun pull() {
        val c = client ?: return
        val (path, q) = prefsPath() ?: return
        val key = currentKey ?: return
        val remote = runCatching {
            val o = JsonConfig.parseToJsonElement(c.request("GET", path, *q)).jsonObject
            val raw = ((o["CustomPrefs"] as? JsonObject)?.get(PREF_KEY) as? JsonPrimitive)?.content
            raw?.let { JsonConfig.decodeFromString(PhoneProfile.serializer(), it) }
        }.getOrElse { Log.info("Synchronisation des réglages indisponible : ${it.message}"); syncState.value = "Synchronisation indisponible"; return }
        if (key != currentKey) return
        if (remote == null) {
            // rien encore sur le serveur pour ce compte : on y met les réglages de ce téléphone
            if (current.value.updatedAt > 0) push() else syncState.value = "À jour avec le serveur"
        } else if (remote.updatedAt > current.value.updatedAt) {
            current.value = remote
            all = all + (key to remote)
            save()
            Log.info("Réglages du téléphone récupérés depuis le serveur")
            syncState.value = "Réglages récupérés du serveur"
        } else if (remote.updatedAt < current.value.updatedAt) push()
        else syncState.value = "À jour avec le serveur"
    }

    private suspend fun push() {
        val c = client ?: return
        val (path, q) = prefsPath() ?: return
        runCatching {
            // on relit l'objet complet pour ne rien écraser d'autre
            val o = runCatching { JsonConfig.parseToJsonElement(c.request("GET", path, *q)).jsonObject }.getOrNull()
            val body = buildJsonObject {
                o?.forEach { (k, v) -> if (k != "CustomPrefs") put(k, v) }
                if (o == null) {
                    put("Id", PREFS_ID); put("Client", CLIENT); put("SortBy", "SortName"); put("SortOrder", "Ascending")
                    put("RememberIndexing", false); put("RememberSorting", false); put("ScrollDirection", "Horizontal")
                    put("ShowBackdrop", true); put("ShowSidebar", false); put("PrimaryImageHeight", 250)
                    put("PrimaryImageWidth", 250); put("IndexBy", "SortName")
                }
                put("CustomPrefs", buildJsonObject {
                    (o?.get("CustomPrefs") as? JsonObject)?.forEach { (k, v) -> if (k != PREF_KEY) put(k, v) }
                    put(PREF_KEY, JsonConfig.encodeToString(PhoneProfile.serializer(), current.value))
                })
            }
            c.request("POST", path, *q, json = body)
            syncState.value = "Enregistré sur le serveur"
        }.onFailure { Log.info("Envoi des réglages au serveur impossible : ${it.message}"); syncState.value = "Enregistré sur ce téléphone seulement" }
    }

    fun syncNow() { scope.launch { pull() } }

    companion object {
        const val PREFS_ID = "jellygames-phone"
        const val CLIENT = "jellygames-phone"
        const val PREF_KEY = "jellygames.phone.profile"
    }
}
