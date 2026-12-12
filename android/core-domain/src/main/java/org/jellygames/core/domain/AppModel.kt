package org.jellygames.core.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jellygames.core.api.ApiException
import org.jellygames.core.api.AuthResult
import org.jellygames.core.api.Game
import org.jellygames.core.api.GameSession
import org.jellygames.core.api.JellyfinClient
import org.jellygames.core.api.LiveGame
import org.jellygames.core.api.Log
import org.jellygames.core.api.Prefs
import org.jellygames.core.api.SteamAccounts
import org.jellygames.core.api.readable
import org.jellygames.core.stream.StreamSettings

/** Ce qui distingue les deux apps. */
data class AppConfig(
    val version: String,
    val streamDefaults: StreamSettings.Companion.Defaults,
    /** Chat et salon dans le menu en jeu. */
    val social: Boolean,
    /** Chaîne « Derniers jeux » sur l'écran d'accueil (sinon Watch Next seulement). */
    val homeChannel: Boolean,
    val playerActivity: Class<*>,
    val mainActivity: Class<*>,
    val channelLogo: Int,
    /** Manette déjà retenue pour cette personne et ce modèle : on lance sans redemander. */
    val skipKnownPad: Boolean = false,
)

/** Ce que l'on lance dans le lecteur. */
data class PlayRequest(
    val name: String,
    val gameId: String? = null,
    /** Partie d'un autre joueur : rejoindre (« play ») ou regarder (« watch »). */
    val liveId: String? = null,
    val liveUser: String? = null,
    val role: String = "play",
    /** Session de configuration (ex. « /Games/Me/Steam/Setup ») au lieu d'un jeu. */
    val setupPath: String? = null,
    /** Reprendre la partie en cours. */
    val resume: Boolean = false,
) {
    fun toIntent(i: Intent): Intent = i.putExtra("name", name).putExtra("gameId", gameId).putExtra("liveId", liveId)
        .putExtra("liveUser", liveUser).putExtra("role", role).putExtra("setupPath", setupPath).putExtra("resume", resume)

    companion object {
        fun from(i: Intent) = PlayRequest(
            name = i.getStringExtra("name") ?: "Partie",
            gameId = i.getStringExtra("gameId"),
            liveId = i.getStringExtra("liveId"),
            liveUser = i.getStringExtra("liveUser"),
            role = i.getStringExtra("role") ?: "play",
            setupPath = i.getStringExtra("setupPath"),
            resume = i.getBooleanExtra("resume", false),
        )
    }
}

/** État de l'app : connexion, bibliothèque, disponibilité, carrousel, En direct, Ajouter. */
class AppModel(context: Context, val config: AppConfig) {
    /** LOGIN : ajouter une personne ; PROFILES : « Qui joue ? » ; LIBRARY : la bibliothèque. */
    enum class Screen { LOGIN, PROFILES, LIBRARY }

    val appContext: Context = context.applicationContext
    val prefs = Prefs(appContext)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val screen = MutableStateFlow(Screen.LOGIN)
    val games = MutableStateFlow<List<Game>>(emptyList())
    val currentSession = MutableStateFlow<GameSession?>(null)
    val live = MutableStateFlow<List<LiveGame>>(emptyList())
    val loading = MutableStateFlow(false)
    val loadedOnce = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val userName = MutableStateFlow(prefs.userName)
    /** Les personnes qui se sont connectées sur cette TV (la plus récente d'abord). */
    val profiles = MutableStateFlow(prefs.profiles())
    /** La personne connectée. */
    val profile = MutableStateFlow<org.jellygames.core.api.Profile?>(null)
    val steamAccounts = MutableStateFlow<SteamAccounts?>(null)
    val canUseCatalog = MutableStateFlow(false)
    /** Le carrousel : la partie en cours (ou le dernier jeu lancé) puis 6 jeux au hasard. */
    val featured = MutableStateFlow<List<Game>>(emptyList())
    /** Jeu à ouvrir (lien jellygames://game/<id>). */
    val openGameRequest = MutableStateFlow<String?>(null)

    var client: JellyfinClient = makeClient(prefs.server, null)
        private set

    private var featuredDrawn = false
    private var availabilityJob: Job? = null
    private var liveJob: Job? = null
    /** Le lecteur est ouvert : on n'interroge rien. */
    @Volatile var playing = false

    init {
        val list = profiles.value
        val cur = list.firstOrNull { it.key == prefs.currentProfile } ?: list.firstOrNull()
        when {
            list.size >= 2 -> screen.value = Screen.PROFILES        // à l'ouverture : « Qui joue ? »
            cur != null -> activate(cur)
        }
    }

    private fun makeClient(server: String, token: String?): JellyfinClient {
        val url = JellyfinClient.parseServer(server) ?: JellyfinClient.parseServer("http://jellyfin.local:8096")!!
        return JellyfinClient(url, token, prefs.deviceId, config.version)
    }

    val canAdd: Boolean
        get() = canUseCatalog.value || steamAccounts.value?.let { it.accounts.isNotEmpty() || it.canOwn == true } == true

    // ---------------------------------------------------------------- connexion

    /** Adresse saisie → client. Renvoie un message d'erreur, ou null. */
    fun setServer(s: String): String? {
        val u = JellyfinClient.parseServer(s) ?: return "Adresse de serveur invalide."
        val str = u.toString().trimEnd('/')
        prefs.server = str
        client = JellyfinClient(u, null, prefs.deviceId, config.version)
        return null
    }

    fun finishLogin(r: AuthResult) {
        val server = client.baseUrl.toString().trimEnd('/')
        val old = profiles.value.firstOrNull { it.server == server && it.userId == r.user.id }
        val pr = org.jellygames.core.api.Profile(server, r.user.id, r.user.name ?: "Joueur", prefs.sealToken(r.accessToken),
            System.currentTimeMillis(), old?.pads ?: emptyMap())
        prefs.upsertProfile(pr)
        profiles.value = prefs.profiles()
        Log.info("Connecté en tant que ${r.user.name ?: r.user.id}")
        error.value = null
        activate(pr)
    }

    /** Passe à une personne connue : son serveur, son jeton, sa bibliothèque. */
    fun selectProfile(pr: org.jellygames.core.api.Profile) {
        clearSession()
        activate(pr.copy(lastUsed = System.currentTimeMillis()).also { prefs.upsertProfile(it); profiles.value = prefs.profiles() })
    }

    private fun activate(pr: org.jellygames.core.api.Profile) {
        val token = prefs.tokenOf(pr)
        if (token == null) {           // jeton illisible (clé du Keystore perdue) : se reconnecter
            prefs.server = pr.server
            client = makeClient(pr.server, null)
            error.value = "Reconnecte-toi, ${pr.userName}."
            screen.value = Screen.LOGIN
            return
        }
        client = makeClient(pr.server, token)
        prefs.server = pr.server
        prefs.currentProfile = pr.key
        prefs.userName = pr.userName
        userName.value = pr.userName
        profile.value = pr
        screen.value = Screen.LIBRARY
        scope.launch {
            if (pr.userId.isEmpty()) fillUserId(pr)
            refresh()
        }
    }

    /** Profil venu de l'ancienne version (sans identifiant de compte) : on le complète. */
    private suspend fun fillUserId(pr: org.jellygames.core.api.Profile) {
        val id = runCatching {
            (org.jellygames.core.api.JsonConfig.parseToJsonElement(client.request("GET", "/Users/Me")) as kotlinx.serialization.json.JsonObject)
                .let { (it["Id"] as kotlinx.serialization.json.JsonPrimitive).content }
        }.getOrNull() ?: return
        prefs.removeProfile(pr.key)
        val fixed = pr.copy(userId = id)
        prefs.upsertProfile(fixed)
        prefs.currentProfile = fixed.key
        profiles.value = prefs.profiles()
        profile.value = fixed
    }

    /** Retient la manette choisie par la personne connectée pour ce modèle de manette. */
    fun rememberPad(model: String, type: String) {
        val pr = profile.value ?: return
        if (model.isEmpty() || pr.pads[model] == type) return
        val upd = pr.copy(pads = pr.pads + (model to type))
        prefs.upsertProfile(upd)
        profile.value = upd
        profiles.value = prefs.profiles()
    }

    /** Dernière manette choisie par la personne (pour les menus : nintendo par position ou par lettre). */
    var lastPadType: String? = null

    /** Image de la personne sur son serveur (anonyme dans Jellyfin), null si elle n'en a pas. */
    fun avatarUrl(pr: org.jellygames.core.api.Profile): String? = pr.userId.takeIf { it.isNotEmpty() }?.let {
        "${pr.server}/Users/$it/Images/Primary?maxHeight=240&quality=90"
    }

    private fun clearSession() {
        games.value = emptyList(); live.value = emptyList(); featured.value = emptyList()
        steamAccounts.value = null; canUseCatalog.value = false
        currentSession.value = null
        featuredDrawn = false
        loadedOnce.value = false
        availabilityJob?.cancel(); availabilityJob = null
        error.value = null
    }

    /** « Changer de personne » : retour à « Qui joue ? » (la personne reste connue). */
    fun switchProfile() {
        clearSession()
        profiles.value = prefs.profiles()
        screen.value = if (profiles.value.isEmpty()) Screen.LOGIN else Screen.PROFILES
    }

    /** Retour depuis « Qui joue ? » : la bibliothèque de la personne en cours (s'il y en a une). */
    fun backToLibrary(): Boolean {
        val pr = profile.value ?: return false
        if (profiles.value.none { it.key == pr.key }) return false
        screen.value = Screen.LIBRARY
        scope.launch { refresh() }
        return true
    }

    /** « Connecter une autre personne » : l'écran de connexion (Retour revient à « Qui joue ? »). */
    fun addPerson() {
        clearSession()
        screen.value = Screen.LOGIN
    }

    /** Oublier une personne sur cette TV : son jeton est révoqué sur le serveur. */
    fun removeProfile(pr: org.jellygames.core.api.Profile) {
        prefs.tokenOf(pr)?.let { t -> val c = makeClient(pr.server, t); scope.launch { c.logout() } }
        prefs.removeProfile(pr.key)
        profiles.value = prefs.profiles()
        if (profile.value?.key == pr.key) {
            profile.value = null
            HomeScreen.clear(appContext)
            clearSession()
            screen.value = if (profiles.value.isEmpty()) Screen.LOGIN else Screen.PROFILES
        }
    }

    /** Se déconnecter = oublier la personne connectée. */
    fun logout() { profile.value?.let { removeProfile(it) } ?: run { screen.value = Screen.LOGIN } }

    fun changeServer() = addPerson()

    // ---------------------------------------------------------------- bibliothèque

    suspend fun refresh() {
        if (client.token == null) return
        loading.value = true
        try {
            val lv = scope.async { runCatching { client.live() }.getOrNull() }
            val sa = scope.async { client.steamAccounts() }
            val cat = scope.async { client.canUseCatalog() }
            val lib = client.library()
            games.value = lib.games
            currentSession.value = lib.session
            Log.info("Bibliothèque : ${lib.games.size} jeux — " +
                lib.games.groupBy { it.group }.map { "${it.key} ${it.value.size}" }.sorted().joinToString(", "))
            drawFeatured()
            steamAccounts.value = sa.await()
            canUseCatalog.value = cat.await()
            lv.await()?.let { live.value = it }
            error.value = null
            loadedOnce.value = true
            watchAvailability()
            HomeScreen.update(this)
        } catch (e: ApiException) {
            if (e.status == 401) {
                // jeton révoqué ou expiré : on oublie ce jeton, la personne se reconnecte
                val who = profile.value
                who?.let { prefs.removeProfile(it.key); profiles.value = prefs.profiles(); profile.value = null }
                prefs.server = who?.server ?: prefs.server
                clearSession()
                screen.value = Screen.LOGIN
                error.value = "Session expirée${who?.let { ", " + it.userName } ?: ""} : reconnecte-toi."
            } else error.value = e.message
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error.value = e.readable()
        } finally {
            loading.value = false
        }
    }

    /** Quels jeux peuvent démarrer : toutes les 10 s, mis à jour sans recharger. */
    private fun watchAvailability() {
        if (availabilityJob != null) return
        availabilityJob = scope.launch {
            while (isActive) {
                delay(10_000)
                if (screen.value != Screen.LIBRARY || playing || loading.value) continue
                val av = runCatching { client.availability() }.getOrNull() ?: continue
                var changed = false
                val next = games.value.map { g ->
                    val reason = av[g.id]
                    if (g.unavailable != reason && (av.containsKey(g.id) || g.unavailable != null)) {
                        changed = true; g.copy(unavailable = reason)
                    } else g
                }
                if (changed) { games.value = next; featured.value = featured.value.map { f -> next.firstOrNull { it.id == f.id } ?: f } }
            }
        }
    }

    /** La liste « En direct » tenue à jour (toutes les 8 s) tant que l'accueil est affiché. */
    fun watchLive(active: Boolean) {
        liveJob?.cancel(); liveJob = null
        if (!active) return
        liveJob = scope.launch {
            while (isActive) {
                if (!playing && screen.value == Screen.LIBRARY) refreshLive()
                delay(8000)
            }
        }
    }

    suspend fun refreshLive() { runCatching { client.live() }.getOrNull()?.let { live.value = it } }

    suspend fun stopSession() {
        client.stopSession()
        currentSession.value = null
        refresh()
    }

    val groupedGames: List<Pair<String, List<Game>>>
        get() = games.value.groupBy { it.group }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .map { (k, v) -> k to v.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }

    fun game(id: String?): Game? = id?.let { i -> games.value.firstOrNull { it.id == i } }

    fun isRunning(g: Game) = currentSession.value?.recompId == g.id

    /** Carrousel : partie en cours ou dernier lancé, puis 6 jeux jouables avec un fond, au hasard. */
    fun drawFeatured(force: Boolean = false) {
        if (!force && featuredDrawn && featured.value.all { game(it.id) != null }) {
            featured.value = featured.value.mapNotNull { game(it.id) }      // même tirage, jeux à jour
            return
        }
        val out = mutableListOf<Game>()
        (game(currentSession.value?.recompId) ?: prefs.launchedGames.firstNotNullOfOrNull { game(it) })?.let { out += it }
        out += games.value.filter { g ->
            g.isReady && g.install == null && g.artVersion("background") != null && out.none { it.id == g.id }
        }.shuffled().take(6)
        featured.value = out
        featuredDrawn = out.isNotEmpty()
    }

    /** Derniers jeux lancés qui existent encore. */
    val recentGames: List<Game> get() = prefs.launchedGames.mapNotNull { game(it) }

    // ---------------------------------------------------------------- parties

    private fun rememberLaunched(id: String) {
        prefs.launchedGames = listOf(id) + prefs.launchedGames.filter { it != id }
        featuredDrawn = false       // au retour : ce jeu en premier, nouveau tirage pour la suite
    }

    fun startPlayer(context: Context, req: PlayRequest) {
        req.gameId?.let { if (req.liveId == null) rememberLaunched(it) }
        val i = req.toIntent(Intent(context, config.playerActivity))
        if (context !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }

    /** Jouer, ou reprendre si c'est la partie en cours. */
    fun play(context: Context, g: Game) {
        if (isRunning(g)) return resumeCurrent(context)
        startPlayer(context, PlayRequest(name = g.name, gameId = g.id))
    }

    fun resumeCurrent(context: Context) {
        val s = currentSession.value ?: return
        val g = game(s.recompId)
        startPlayer(context, PlayRequest(name = s.recompName ?: g?.name ?: "Partie en cours", gameId = g?.id, resume = true))
    }

    fun join(context: Context, l: LiveGame, role: String) {
        val g = game(l.recompId)
        startPlayer(context, PlayRequest(name = l.recompName ?: g?.name ?: "Partie", gameId = g?.id,
            liveId = l.id, liveUser = l.userName, role = role))
    }

    fun openSetup(context: Context, path: String, name: String) =
        startPlayer(context, PlayRequest(name = name, setupPath = path))

    /** Liens de l'écran d'accueil : jellygames://game/<id> (page du jeu) ou jellygames://play/<id>. */
    fun handleLink(context: Context, uri: Uri?) {
        if (uri?.scheme != "jellygames" || screen.value != Screen.LIBRARY) return
        val id = uri.lastPathSegment ?: return
        scope.launch {
            if (game(id) == null) refresh()
            val g = game(id) ?: return@launch
            Log.info("Lien d'accueil : ${uri.host} ${g.name}")
            if (uri.host == "play" && (isRunning(g) || g.playable)) play(context, g)
            else openGameRequest.value = g.id
        }
    }

    companion object {
        lateinit var instance: AppModel
            private set

        fun init(context: Context, config: AppConfig): AppModel {
            if (!::instance.isInitialized) instance = AppModel(context, config)
            return instance
        }
    }
}
