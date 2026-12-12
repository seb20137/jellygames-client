package org.jellygames.phone.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.ApiException
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.api.Profile
import org.jellygames.core.api.readable
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.DiscoveredServer
import org.jellygames.core.domain.discoverServers
import org.jellygames.phone.BAR_SPACE
import org.jellygames.phone.LayoutEditorActivity
import org.jellygames.phone.touch.Consoles
import org.jellygames.core.domain.R as DR

// ------------------------------------------------------------------------------------ connexion

@Composable
fun LoginScreen(model: AppModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(model.prefs.server) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(model.error.value) }
    var busy by remember { mutableStateOf(false) }
    var quickCode by remember { mutableStateOf<String?>(null) }
    var quickJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var found by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
    val profiles by model.profiles.collectAsState()
    LaunchedEffect(Unit) { found = discoverServers(ctx) }

    fun apply(): Boolean { model.setServer(server)?.let { message = it; return false }; return true }
    fun login() {
        if (busy || user.isEmpty() || !apply()) return
        busy = true; message = null
        scope.launch {
            try { model.finishLogin(model.client.login(user, pass)) }
            catch (e: Exception) { message = if ((e as? ApiException)?.status == 401) "Identifiants incorrects." else e.readable() }
            finally { busy = false }
        }
    }
    fun quick() {
        if (!apply()) return
        message = null
        quickJob?.cancel()
        quickJob = scope.launch {
            try {
                val st = model.client.quickConnectInitiate()
                quickCode = st.code
                while (true) {
                    delay(3000)
                    if (model.client.quickConnectState(st.secret).authenticated == true) {
                        model.finishLogin(model.client.quickConnectAuthenticate(st.secret)); return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                quickCode = null
                message = if ((e as? ApiException)?.status == 401) "La connexion rapide est désactivée sur ce serveur." else e.readable()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageBackground()
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 480.dp).fillMaxWidth().statusBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (profiles.isNotEmpty()) Pill("‹ Qui joue ?", { model.switchProfile() }, small = true)
            Box(Modifier.height(28.dp))
            Title("JellyGames", size = 38)
            Sub("Connecte-toi à ton serveur Jellyfin.", size = 17)
            if (found.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(found.take(3)) { s -> Chip("📡 ${s.name ?: s.address}", server == s.address) { server = s.address } }
            }
            GlassField(server, { server = it }, "Serveur (ex. http://192.168.1.10:8096)", Modifier.fillMaxWidth(), keyboard = KeyboardType.Uri)
            Segmented(listOf("Connexion rapide", "Mot de passe"), if (usePassword) 1 else 0, { usePassword = it == 1 }, Modifier.fillMaxWidth())
            if (usePassword) {
                GlassField(user, { user = it }, "Nom d'utilisateur", Modifier.fillMaxWidth())
                GlassField(pass, { pass = it }, "Mot de passe", Modifier.fillMaxWidth(), password = true, imeAction = ImeAction.Done) { login() }
                PrimaryButton(if (busy) "Connexion…" else "Se connecter", ::login, Modifier.fillMaxWidth(), enabled = user.isNotEmpty() && !busy)
            } else {
                Sub("Un code s'affiche : saisis-le dans Jellyfin sur un autre appareil déjà connecté (Profil › Connexion rapide).", size = 14)
                PrimaryButton("Obtenir un code", ::quick, Modifier.fillMaxWidth(), enabled = server.isNotBlank())
            }
            message?.let { Text(it, color = Red, fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
        quickCode?.let { code ->
            GlassDialog("Connexion rapide", {}, actions = {
                SecondaryButton("Annuler", { quickJob?.cancel(); quickCode = null }, Modifier.fillMaxWidth())
            }) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(code, fontSize = 46.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp, fontFamily = FontFamily.Monospace, color = Color.White)
                    Sub("Dans Jellyfin sur un autre appareil : Profil › Connexion rapide, puis saisis ce code.", size = 14)
                    Spinner(22.dp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ « Qui joue ? »

private val AVATAR_COLORS = listOf(Color(0xFF5E5CE6), Color(0xFF0A84FF), Color(0xFF30B0C7), Color(0xFF34C759),
    Color(0xFFFF9F0A), Color(0xFFFF375F), Color(0xFFBF5AF2))

fun avatarColor(name: String) = AVATAR_COLORS[(name.hashCode() and 0x7fffffff) % AVATAR_COLORS.size]

/** Les personnes de ce téléphone (chacune garde compte, manettes, dispositions, qualité). Appui long : retirer. */
@Composable
fun ProfilesScreen(model: AppModel) {
    val profiles by model.profiles.collectAsState()
    var removing by remember { mutableStateOf<Profile?>(null) }
    Box(Modifier.fillMaxSize()) {
        PageBackground()
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterVertically)) {
            Title("Qui joue ?", size = 36)
            LazyVerticalGrid(GridCells.Adaptive(130.dp), Modifier.widthIn(max = 640.dp), horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)) {
                items(profiles, key = { it.key }) { p ->
                    PersonTile(p.userName, p.host, avatarColor(p.userName), model.avatarUrl(p), false, { model.selectProfile(p) }, { removing = p })
                }
                item { PersonTile("Ajouter une personne", "Connexion rapide ou mot de passe", null, null, true, { model.addPerson() }, {}) }
            }
            Sub("Appui long sur une personne pour la retirer de ce téléphone.", color = Tertiary, size = 13)
        }
        removing?.let { p ->
            GlassDialog("Retirer ${p.userName} de ce téléphone ?", { removing = null }, actions = {
                PrimaryButton("Retirer", { removing = null; model.removeProfile(p) }, Modifier.fillMaxWidth(), danger = true)
                SecondaryButton("Garder ${p.userName}", { removing = null }, Modifier.fillMaxWidth())
            }) {
                Sub("Son compte n'est pas supprimé : il faudra seulement se reconnecter. Ses réglages restent sur le serveur s'ils y ont été enregistrés.", size = 14)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonTile(name: String, sub: String, color: Color?, image: String?, plus: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    var imageFailed by remember(image) { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    Column(Modifier.pressable(src, 0.94f).combinedClickable(src, null, onLongClick = onLongClick, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(106.dp).let { if (color != null) it.clip(CircleShape).background(color).glassLight(CircleShape, 0.8f) else it.liquidGlass(CircleShape) },
            contentAlignment = Alignment.Center) {
            if (plus) Text("+", fontSize = 46.sp, fontWeight = FontWeight.Light, color = Color.White)
            else {
                Text(name.take(1).uppercase(), fontSize = 42.sp, fontFamily = Inter, fontWeight = FontWeight.Bold, color = Color.White)
                if (image != null && !imageFailed) Artwork(image, Modifier.fillMaxSize().clip(CircleShape)) { imageFailed = true }
            }
        }
        Text(name, color = Color.White, fontFamily = Inter, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
        Text(sub, color = Tertiary, fontFamily = Inter, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

// ------------------------------------------------------------------------------------ accueil

/** Accueil : carrousel à la une, puis Reprendre, En direct et un rayon par console. Tirer pour actualiser. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: AppModel, onOpen: (Game) -> Unit, onLive: (LiveGame) -> Unit, onResume: () -> Unit,
               onConsole: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val games by model.games.collectAsState()
    val featured by model.featured.collectAsState()
    val session by model.currentSession.collectAsState()
    val live by model.live.collectAsState()
    val loading by model.loading.collectAsState()
    val loadedOnce by model.loadedOnce.collectAsState()
    val error by model.error.collectAsState()
    val user by model.userName.collectAsState()
    val wide = isWide()
    val posterW = if (wide) 250.dp else 170.dp
    val look by org.jellygames.phone.Phone.store.current.collectAsState()

    PullToRefreshBox(loading && loadedOnce, { scope.launch { model.refresh() } }, Modifier.fillMaxSize().background(Color.Black)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BAR_SPACE), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            item {
                Box {
                    if (featured.isNotEmpty()) FeaturedCarousel(model, featured, onOpen, wide)
                    else Box(Modifier.fillMaxWidth().height(if (wide) 300.dp else 220.dp).glassSource()
                        .background(Brush.verticalGradient(listOf(Color(0xFF26264A), Color.Black))))
                    Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("JellyGames", Modifier.weight(1f), color = Color.White, fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Pill(user ?: "Moi", { model.switchProfile() }, icon = DR.drawable.ic_group, small = true)
                    }
                }
            }
            error?.let { e -> item { Text(e, Modifier.padding(horizontal = 16.dp), color = Red, fontFamily = Inter, fontSize = 15.sp) } }
            if (!loadedOnce && games.isEmpty()) item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(20.dp); Sub("Chargement de la bibliothèque…")
                }
            }
            session?.let { s ->
                item {
                    Shelf("Reprendre") {
                        val g = model.game(s.recompId)
                        item { Poster(model, g, s.recompName ?: g?.name ?: "Partie en cours", "En cours", Green, posterW, onClick = onResume) }
                    }
                }
            }
            if (live.isNotEmpty()) item {
                Shelf("En direct") {
                    items(live, key = { "live" + it.id }) { l ->
                        Poster(model, model.game(l.recompId), "${l.userName ?: "?"} · ${l.recompName ?: "jeu"}", if (l.isFull) "Complet" else "En direct",
                            if (l.isFull) Gray else Red, posterW, l.subtitle) { onLive(l) }
                    }
                }
            }
            val groups = model.groupedGames
            // un rayon « Consoles » : chaque console a sa page
            if (groups.size > 1) item(key = "consoles") {
                Shelf("Consoles") {
                    items(groups, key = { "console:" + it.first }) { (group, _) ->
                        ConsoleTile(group, if (wide) 240.dp else 180.dp) { onConsole(group) }
                    }
                }
            }
            groups.forEach { (group, list) ->
                item(key = "shelf-$group") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConsoleTitle(group, list.size, look.homeLogos) { onConsole(group) }
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(list.take(SHELF_LIMIT), key = { it.id }) { g ->
                                val (badge, color) = badgeOf(g, session?.recompId == g.id)
                                Poster(model, g, g.name, badge, color, posterW, g.install?.text, showName = look.homeNames) { onOpen(g) }
                            }
                            item(key = "more:$group") { ShowAllTile(group, posterW) { onConsole(group) } }
                        }
                    }
                }
            }
            if (loadedOnce && games.isEmpty()) item {
                GlassCard(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text("Aucun jeu pour l'instant", color = Color.White, fontFamily = Inter, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Sub("Ajoute des jeux Steam ou des ROM depuis l'onglet Ajouter, ou demande à un administrateur.")
                }
            }
        }
    }
}

/** Badge d'un jeu : En cours, Installation / Erreur, Bientôt, Indisponible (comme l'Apple TV). */
fun badgeOf(g: Game, running: Boolean): Pair<String?, Color> = when {
    running -> "En cours" to Green
    g.install != null -> (if (g.install?.error == true) "Erreur" else "Installation") to (if (g.install?.error == true) Red else Blue)
    !g.isReady -> "Bientôt" to Gray
    g.unavailable != null -> "Indisponible" to Gray
    else -> null to Color.Transparent
}

/** Un rayon. `onTitle` : le titre ouvre la page de toute la console (« Nintendo 64 · 7 › »). */
@Composable
private fun Shelf(title: String, onTitle: (() -> Unit)? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = 10.dp).clip(CircleShape).let { if (onTitle != null) it.clickable(onClick = onTitle) else it }
            .padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontFamily = Inter, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (onTitle != null) Text("  ›", color = Secondary, fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/** Affiche 16:9 arrondie avec reflet et liseré, badge en haut à gauche ; rétrécit à l'appui. */
@Composable
fun Poster(model: AppModel, g: Game?, title: String, badge: String?, badgeColor: Color, width: Dp?, sub: String? = null,
           showName: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    Column((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).pressable(src, 0.95f).clickable(src, null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(Color.White.copy(alpha = 0.07f)).glassLight(shape, 0.55f)) {
            val url = g?.let { model.client.posterUrl(it) }
            Artwork(url, Modifier.fillMaxSize())
            if (url == null) Text(title, Modifier.align(Alignment.Center).padding(10.dp), color = Color.White, fontFamily = Inter, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
            badge?.let { Badge(it, badgeColor, Modifier.align(Alignment.TopStart).padding(7.dp)) }
        }
        // noms masqués (réglage) : seulement quand l'affiche a une image
        if (showName || g == null || model.client.posterUrl(g) == null) {
            Text(title, color = Color.White.copy(alpha = 0.92f), fontFamily = Inter, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            sub?.let { Text(it, color = Tertiary, fontFamily = Inter, fontSize = 12.sp, maxLines = 1) }
        }
    }
}

/** Carrousel à la une : balayage horizontal, défilement automatique toutes les 7 s ; l'image est floutée par le verre. */
@Composable
private fun FeaturedCarousel(model: AppModel, games: List<Game>, onOpen: (Game) -> Unit, wide: Boolean) {
    val pager = rememberPagerState { games.size }
    val session by model.currentSession.collectAsState()
    LaunchedEffect(games.size, pager.isScrollInProgress) {
        if (games.size < 2) return@LaunchedEffect
        while (true) {
            delay(7000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % games.size)
        }
    }
    Box(Modifier.fillMaxWidth().height(if (wide) 400.dp else 320.dp)) {
        HorizontalPager(pager, Modifier.fillMaxSize().glassSource()) { i ->
            val g = games[i]
            Box(Modifier.fillMaxSize().clickable { onOpen(g) }) {
                Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.3f to Color.Transparent,
                    0.55f to Color.Transparent, 1f to Color.Black)))
            }
        }
        val g = games[pager.currentPage.coerceIn(0, games.size - 1)]
        var logoFailed by remember(g.id) { mutableStateOf(false) }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session?.recompId == g.id) Badge("En cours", Green)
            val logo = model.client.artUrl(g, "logo")
            if (logo != null && !logoFailed) Artwork(logo, Modifier.heightIn(max = 72.dp).widthIn(max = 240.dp), ContentScale.Fit, Alignment.BottomStart) { logoFailed = true }
            else Title(g.name, size = 26)
            Sub(g.infoLine, size = 13, maxLines = 1)
            Pill(if (session?.recompId == g.id) "Reprendre" else "Voir le jeu", { onOpen(g) }, icon = DR.drawable.ic_play_arrow, small = true)
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(18.dp).liquidGlass(CircleShape, 0.6f).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(games.size) { i ->
                Box(Modifier.size(if (i == pager.currentPage) 16.dp else 6.dp, 6.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.4f)))
            }
        }
    }
}

// ------------------------------------------------------------------------------------ page d'un jeu

@Composable
fun DetailScreen(model: AppModel, gameId: String, onBack: () -> Unit, onPlay: (Game) -> Unit, onResume: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val games by model.games.collectAsState()
    val session by model.currentSession.collectAsState()
    val g = games.firstOrNull { it.id == gameId } ?: return
    val running = session?.recompId == g.id
    var stopping by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var logoFailed by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LaunchedEffect(gameId) { model.client.prepare(g) }      // le serveur prépare à l'avance (VM, cache)
        // grand fond fixe : le verre des boutons le floute
        Box(Modifier.fillMaxSize().glassSource()) {
            Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.35f to Color.Black.copy(alpha = 0.15f),
                0.6f to Color.Black.copy(alpha = 0.75f), 1f to Color.Black)))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 18.dp)) {
            Box(Modifier.height(if (isWide()) 300.dp else 220.dp))
            Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val logo = model.client.artUrl(g, "logo")
                if (logo != null && !logoFailed) Artwork(logo, Modifier.heightIn(max = 96.dp).widthIn(max = 300.dp), ContentScale.Fit, Alignment.BottomStart) { logoFailed = true }
                else Title(g.name, size = 32)
                Sub(g.infoLine, size = 14)
                if (running) Row(Modifier.liquidGlass(CircleShape, 0.6f).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(8.dp).background(Green, CircleShape))
                    Text("Partie en cours", color = Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                // comme l'appli Retroid : les capsules côte à côte, sur une ligne, même hauteur
                val trailer = g.video?.takeIf { it.isNotBlank() }
                fun openTrailer() = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${Uri.encode(trailer)}")))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val i = g.install
                    val main = Modifier.weight(1.15f)
                    val side = Modifier.weight(1f)
                    when {
                        running -> RowButton("Reprendre", DR.drawable.ic_play_arrow, main, primary = true, onClick = onResume)
                        i != null -> RowButton("Installation", DR.drawable.ic_download, main, primary = true, enabled = false) {}
                        !g.isReady -> RowButton("Pas prêt", DR.drawable.ic_hourglass_top, main, primary = true, enabled = false) {}
                        g.unavailable != null -> RowButton("Indisponible", DR.drawable.ic_block, main, primary = true, enabled = false) {}
                        else -> RowButton("Jouer", DR.drawable.ic_play_arrow, main, primary = true) { onPlay(g) }
                    }
                    // contrôles tactiles : l'icône seule, bouton rond en verre à la hauteur des capsules
                    RoundGlassButton(DR.drawable.ic_sports_esports, "Contrôles tactiles", 52.dp) {
                        LayoutEditorActivity.open(ctx, Consoles.keyOf(g.group), g.id)
                    }
                    when {
                        running -> RowButton(if (stopping) "Arrêt…" else "Arrêter", DR.drawable.ic_stop, side, danger = true) { if (!stopping) confirmStop = true }
                        trailer != null -> RowButton("Vidéo", DR.drawable.ic_tv, side) { openTrailer() }
                    }
                }
                // installation : l'avancement en clair sous la ligne (la capsule dit seulement « Installation »)
                g.install?.let { Sub(it.text, size = 13) }
                // partie en cours et bande-annonce : elle passe en dessous, en petit
                if (running && trailer != null) Pill("Bande-annonce", { openTrailer() }, icon = DR.drawable.ic_tv, small = true)
                val reason = when {
                    running -> null
                    g.unavailable != null -> g.unavailable
                    !g.isReady && g.install == null -> "Un administrateur doit encore le configurer."
                    else -> null
                }
                reason?.let { Sub(it, size = 14) }
                g.description?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = Color.White.copy(alpha = 0.9f), fontFamily = Inter, fontSize = 15.sp, lineHeight = 22.sp)
                }
                g.origin?.let { Sub(it, color = Tertiary, size = 13) }
                Box(Modifier.height(32.dp))
            }
        }
        Box(Modifier.statusBarsPadding().padding(10.dp).size(44.dp).liquidGlass(CircleShape).clickable(onClick = onBack),
            contentAlignment = Alignment.Center) {
            Icon(DR.drawable.ic_chevron_left, Color.White, 24.dp)
        }
    }
    if (confirmStop) GlassDialog("Arrêter la partie ?", { confirmStop = false }, actions = {
        PrimaryButton("Arrêter la partie", {
            confirmStop = false; stopping = true
            scope.launch { model.stopSession(); stopping = false }
        }, Modifier.fillMaxWidth(), DR.drawable.ic_stop, danger = true)
        SecondaryButton("Annuler", { confirmStop = false }, Modifier.fillMaxWidth())
    }) {
        Sub("${g.name} se ferme sur le serveur. Pense à sauvegarder dans le jeu avant ; sinon, « Reprendre » le retrouve tel quel.", size = 14)
    }
}

/**
 * Une capsule de la ligne d'actions (Jouer, Contrôles, Arrêter côte à côte) : compacte pour que
 * trois tiennent sur un téléphone, même hauteur pour toutes. Principale : blanche ; sinon verre.
 */
@Composable
private fun RowButton(text: String, icon: Int, modifier: Modifier, primary: Boolean = false, danger: Boolean = false,
                      enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val fg = when {
        primary && enabled -> Color.Black
        primary -> Color.White.copy(alpha = 0.7f)
        danger -> Red
        else -> Color.White
    }
    Row(modifier.height(52.dp).pressable(src, 0.96f)
        .let { if (primary) it.clip(CircleShape).background(if (enabled) Color.White else Color.White.copy(alpha = 0.2f)) else it.liquidGlass(CircleShape, 0.8f) }
        .clickable(src, null, enabled = enabled, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, fg, 19.dp)
        Box(Modifier.width(6.dp))
        Text(text, color = fg, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, softWrap = false)
    }
}


// ------------------------------------------------------------------------------------ En direct

@Composable
fun LiveScreen(model: AppModel, onOpen: (LiveGame) -> Unit) {
    val live by model.live.collectAsState()
    LaunchedEffect(Unit) { model.refreshLive() }
    Box(Modifier.fillMaxSize()) {
        PageBackground(Color(0xFF3A1E2A))
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Title("En direct", Modifier.padding(top = 16.dp), size = 32)
            if (live.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Personne ne joue en ce moment.", color = Color.White, fontFamily = Inter, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Sub("Les parties de tes amis apparaissent ici : tu pourras les rejoindre (joueur 2 à 4) ou les regarder.")
                }
            } else {
                LazyVerticalGrid(GridCells.Adaptive(if (isWide()) 240.dp else 160.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(bottom = BAR_SPACE)) {
                    items(live, key = { it.id }) { l ->
                        Poster(model, model.game(l.recompId), "${l.userName ?: "?"} · ${l.recompName ?: "jeu"}", if (l.isFull) "Complet" else "En direct",
                            if (l.isFull) Gray else Red, null, l.subtitle) { onOpen(l) }
                    }
                }
            }
        }
    }
}

/** « Rejoindre comme joueur N » / « Regarder seulement ». */
@Composable
fun LiveChoice(l: LiveGame, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    GlassDialog("${l.userName ?: "?"} joue à ${l.recompName ?: "un jeu"}", onDismiss, actions = {
        l.freePad?.let { pad -> PrimaryButton("🎮 Rejoindre comme joueur ${pad + 1}", { onPick("play") }, Modifier.fillMaxWidth()) }
        SecondaryButton("👀 Regarder seulement", { onPick("watch") }, Modifier.fillMaxWidth())
        SecondaryButton("Annuler", onDismiss, Modifier.fillMaxWidth())
    }) {
        if (l.players != null && l.maxPlayers != null && l.maxPlayers!! > 1) Sub("${l.players}/${l.maxPlayers} joueurs dans le salon", size = 14)
    }
}
