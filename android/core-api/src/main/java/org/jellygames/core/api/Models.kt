package org.jellygames.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

val JsonConfig = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** Une valeur JSON qui peut arriver en nombre ou en chaîne (versions des images, années, ids). */
@Serializable(with = FlexStringSerializer::class)
data class FlexString(val value: String) {
    override fun toString() = value
}

object FlexStringSerializer : KSerializer<FlexString> {
    override val descriptor = PrimitiveSerialDescriptor("FlexString", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): FlexString {
        if (decoder is JsonDecoder) {
            val e = decoder.decodeJsonElement()
            if (e is JsonPrimitive && e !is JsonNull) {
                val c = e.content
                return FlexString(if (c == "true") "1" else if (c == "false") "0" else c)
            }
            return FlexString("")
        }
        return FlexString(decoder.decodeString())
    }
    override fun serialize(encoder: Encoder, value: FlexString) = encoder.encodeString(value.value)
}

@Serializable
data class InstallStep(
    val step: Int? = null,
    val of: Int? = null,
    val label: String? = null,
    val progress: Int? = null,
    val error: Boolean? = null,
) {
    val text: String
        get() = "Étape ${step ?: 1}/${of ?: 3} · ${label ?: ""}" + (progress?.let { " $it %" } ?: "")
}

@Serializable
data class Game(
    val id: String,
    val name: String,
    val description: String? = null,
    val ready: Boolean? = null,
    val platform: String? = null,
    val system: String? = null,
    val year: FlexString? = null,
    val genre: String? = null,
    val developer: String? = null,
    val art: Map<String, FlexString?>? = null,
    val hasCover: Boolean? = null,
    /** Pourquoi le jeu ne peut pas démarrer maintenant (serveur plein…), null s'il peut. */
    val unavailable: String? = null,
    /** En cours d'installation : « Étape 2/3 · Téléchargement 45 % ». */
    val install: InstallStep? = null,
    val uploadedBy: String? = null,
    val steamOwner: String? = null,
    /** Identifiant d'une vidéo YouTube (bande-annonce), si l'administrateur en a mis une. */
    val video: String? = null,
) {
    val isReady get() = ready ?: true
    /** Console affichée : platform, sinon system, sinon « PC ». */
    val group: String
        get() = platform?.takeIf { it.isNotEmpty() } ?: system?.takeIf { it.isNotEmpty() } ?: "PC"
    val origin: String?
        get() = steamOwner?.takeIf { it.isNotEmpty() }?.let { "Steam de $it" }
            ?: uploadedBy?.takeIf { it.isNotEmpty() }?.let { "Envoyé par $it" }
    val yearText: String? get() = year?.value?.takeIf { it.isNotEmpty() && it != "0" }
    /** Le jeu peut être lancé tout de suite. */
    val playable get() = isReady && install == null && unavailable == null

    fun artVersion(kind: String): String? = art?.get(kind)?.value?.takeIf { it.isNotEmpty() }
    val infoLine: String
        get() = listOfNotNull(group, yearText, genre, developer).joinToString(" · ")
}

@Serializable
data class GameSession(
    val id: String? = null,
    val state: String? = null,
    val status: String? = null,
    val message: String? = null,
    val url: String? = null,
    @SerialName("recomp_id") val recompId: String? = null,
    @SerialName("recomp_name") val recompName: String? = null,
    /** Avancement côté serveur avant la page de jeu (0…100), quand il le donne. */
    val progress: Double? = null,
    val setup: Boolean? = null,
) {
    val isReady get() = status == "ready" && url != null
}

@Serializable
data class LibraryResponse(val games: List<Game> = emptyList(), val session: GameSession? = null)

@Serializable
data class LiveGame(
    val id: String,
    @SerialName("user_name") val userName: String? = null,
    @SerialName("recomp_id") val recompId: String? = null,
    @SerialName("recomp_name") val recompName: String? = null,
    val players: Int? = null,
    @SerialName("max_players") val maxPlayers: Int? = null,
    val viewers: Int? = null,
    val full: Boolean? = null,
    @SerialName("free_pad") val freePad: Int? = null,
) {
    val isFull get() = full == true
    val subtitle: String
        get() {
            val parts = mutableListOf(if (freePad != null) "Rejoindre ou regarder" else "Demander à regarder")
            if (players != null && maxPlayers != null && maxPlayers > 1) parts += "$players/$maxPlayers joueurs"
            if (viewers != null && viewers > 0) parts += "$viewers spectateur${if (viewers > 1) "s" else ""}"
            return parts.joinToString(" · ")
        }
}

@Serializable
data class WatchResult(val state: String? = null, val url: String? = null) {
    val pending get() = state == "pending"
}

@Serializable
data class SteamAccount(
    val id: String,
    val name: String? = null,
    val mine: Boolean? = null,
    val server: Boolean? = null,
    @SerialName("logged_in") val loggedIn: Boolean? = null,
    val configured: Boolean? = null,
    val busy: String? = null,
    val downloading: Boolean? = null,
    @SerialName("share_guide_seen") val shareGuideSeen: Boolean? = null,
    /** Steam a déconnecté ce compte (mot de passe changé, connexion expirée) : à reconnecter. */
    @SerialName("signed_out") val signedOut: Boolean? = null,
) {
    val title: String get() = if (mine == true) "Mon Steam" else (name ?: "Steam")
}

@Serializable
data class SteamAccounts(
    val accounts: List<SteamAccount> = emptyList(),
    @SerialName("can_own") val canOwn: Boolean? = null,
)

@Serializable
data class SteamGame(
    val appid: FlexString,
    val name: String? = null,
    val state: String? = null,
    @SerialName("game_id") val gameId: String? = null,
    val size: Long? = null,
    val progress: Int? = null,
    val header: String? = null,
    val shared: Boolean? = null,
    val install: InstallStep? = null,
) {
    val id get() = appid.value
}

@Serializable
data class SteamLibrary(val account: SteamAccount? = null, val games: List<SteamGame> = emptyList())

/** GET Games/Me : ce que le joueur peut faire et sa dernière manette. */
@Serializable
data class Me(@SerialName("pad_type") val padType: String? = null, val upload: Boolean? = null, val steam: Boolean? = null)

@Serializable
data class AuthUser(@SerialName("Id") val id: String, @SerialName("Name") val name: String? = null)

@Serializable
data class AuthResult(@SerialName("AccessToken") val accessToken: String, @SerialName("User") val user: AuthUser)

@Serializable
data class QuickConnectState(
    @SerialName("Secret") val secret: String,
    @SerialName("Code") val code: String = "",
    @SerialName("Authenticated") val authenticated: Boolean? = null,
)

class ApiException(val status: Int, val text: String) : Exception() {
    override val message: String
        get() = text.ifEmpty {
            when (status) {
                0 -> "Serveur injoignable."
                401 -> "Session expirée : reconnecte-toi."
                403 -> "Tu n'as pas accès à ce jeu."
                409 -> "Ce jeu n'est pas encore prêt."
                503 -> "Serveur plein, réessaie plus tard."
                else -> "Erreur du serveur ($status)."
            }
        }
}

/** Message lisible pour n'importe quelle erreur. */
fun Throwable.readable(): String = when (this) {
    is ApiException -> message
    is java.net.UnknownHostException -> "Serveur introuvable : vérifie l'adresse."
    is java.net.ConnectException -> "Serveur injoignable : vérifie l'adresse et le port."
    is java.net.SocketTimeoutException -> "Le serveur ne répond pas."
    is javax.net.ssl.SSLException -> "Connexion sécurisée impossible (certificat ?)."
    else -> message ?: javaClass.simpleName
}
