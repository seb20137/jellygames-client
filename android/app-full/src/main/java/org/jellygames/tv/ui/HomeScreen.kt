@file:OptIn(ExperimentalFoundationApi::class)

package org.jellygames.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.domain.AppModel
import org.jellygames.tv.InputClock
import org.jellygames.core.domain.R as DR

/** Une affiche des rayons. */
data class PosterData(
    val key: String,
    val title: String,
    val image: String?,
    val subtitle: String? = null,
    val badge: String? = null,
    val badgeColor: Color = Gray,
    val off: Boolean = false,
    val heroGame: Game? = null,
    val onClick: () -> Unit,
)

fun gamePoster(model: AppModel, g: Game, onClick: () -> Unit): PosterData {
    val running = model.isRunning(g)
    val i = g.install
    val (badge, color) = when {
        running -> "En cours" to Green
        i != null -> (if (i.error == true) "Erreur" else "Installation") to (if (i.error == true) Red else Blue)
        !g.isReady -> "Bientôt" to Gray
        g.unavailable != null -> "Indisponible" to Gray
        else -> null to Gray
    }
    return PosterData("g:" + g.id, g.name, model.client.posterUrl(g), i?.text, badge, color, !running && !g.playable, g, onClick)
}

fun livePoster(model: AppModel, l: LiveGame, subtitle: String? = null, onClick: () -> Unit): PosterData {
    val g = model.game(l.recompId)
    return PosterData("live:" + l.id, "${l.userName ?: "?"} joue à ${l.recompName ?: g?.name ?: "un jeu"}",
        g?.let { model.client.posterUrl(it) }, subtitle, if (l.isFull) "Complet" else "● EN DIRECT",
        if (l.isFull) Gray else Red, l.isFull, g, onClick)
}

/** Affiche 16:9 : l'image seule (coins arrondis, effet de sélection), titre et sous-titre dessous. */
@Composable
fun Poster(p: PosterData, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 220.dp, onFocus: () -> Unit = {}) {
    Focusable(p.onClick, modifier.onFocusChanged { if (it.isFocused) onFocus() }) { focused ->
        Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // la taille vient du cadre, pas de l'image
            Box(Modifier.size(width, width * 9 / 16).tvFocus(focused, Shape9).background(Color.White.copy(alpha = 0.08f))) {
                if (p.image != null) Artwork(p.image, Modifier.fillMaxSize(), widthPx = 640, heightPx = 360)
                else T(p.title, Type.headline, Modifier.align(Alignment.Center).padding(8.dp), maxLines = 3)
                if (p.off) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                p.badge?.let { Badge(it, p.badgeColor, Modifier.padding(6.dp)) }
            }
            if (!p.key.startsWith("more:") && (HomeLook.names || p.image == null)) Column {
                T(p.title, Type.callout, color = Color.White.copy(alpha = if (focused) 1f else 0.85f), maxLines = 1)
                p.subtitle?.takeIf { it.isNotEmpty() }?.let { T(it, Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = Tertiary, maxLines = 1) }
            }
        }
    }
}

/** Centre l'élément sélectionné (carrousel). */
private val CenterSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - (containerSize - size) / 2f
}
/** Le défilement vertical est piloté à la main (voir scrollToRow). */
private val NoScrollSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** Onglet « Jeux » : carrousel à la une, puis Reprendre, En direct et un rayon par console. */
@Composable
fun HomeScreen(model: AppModel, focusKey: String?, onFocusKey: (String) -> Unit, openGame: (Game) -> Unit,
               onLive: (LiveGame) -> Unit, topRequester: FocusRequester, onConsole: (String) -> Unit = {},
               entry: FocusRequester? = null) {
    val ctx = LocalContext.current
    val games by model.games.collectAsState()
    val session by model.currentSession.collectAsState()
    val live by model.live.collectAsState()
    val featured by model.featured.collectAsState()
    val error by model.error.collectAsState()
    val loaded by model.loadedOnce.collectAsState()
    var hero by remember { mutableStateOf<Game?>(null) }
    val requesters = remember { mutableStateMapOf<String, FocusRequester>() }
    fun req(key: String) = requesters.getOrPut(key) { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val rowTops = remember { mutableStateMapOf<String, Int>() }
    val defaultSpec = LocalBringIntoViewSpec.current
    var inRows by remember { mutableStateOf(false) }

    LaunchedEffect(featured.firstOrNull()?.id, games.isNotEmpty()) {
        if (hero == null) hero = featured.firstOrNull() ?: model.game(session?.recompId) ?: games.firstOrNull()
    }

    // retour sur l'accueil : la sélection revient là où elle était ; à l'ouverture, sur le carrousel
    LaunchedEffect(featured.firstOrNull()?.id, focusKey) {
        val key = focusKey ?: featured.firstOrNull()?.let { "hero:" + it.id } ?: return@LaunchedEffect
        repeat(8) {
            delay(120)
            if (runCatching { req(key).requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    fun focusedOn(key: String, g: Game?, row: String?) {
        onFocusKey(key)
        if (g != null && g.id != hero?.id) hero = g
        val entering = row != null && !inRows
        inRows = row != null
        scope.launch {
            if (row == null) scroll.animateScrollTo(0, tween(300))
            else {
                // en arrivant dans les rayons, le bloc d'infos s'agrandit d'abord : on attend sa taille finale
                if (entering) delay(320)
                rowTops[row]?.let { top -> scroll.animateScrollTo((top - with(density) { 136.dp.roundToPx() }).coerceAtLeast(0), tween(300)) }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // fond : image du jeu sélectionné, en fondu, avec les dégradés vers le noir
        Box(Modifier.fillMaxSize().glassSource()) {
            AnimatedContent(hero, transitionSpec = { fadeIn(tween(380)) togetherWith fadeOut(tween(380)) }, label = "bg") { g ->
                Box(Modifier.fillMaxSize()) {
                    g?.let { Artwork(model.client.backdropUrl(it), Modifier.fillMaxSize(), widthPx = 1920, heightPx = 1080) }
                }
            }
            Scrims()
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides NoScrollSpec) {
            Column(Modifier.fillMaxSize()
                // flèche bas depuis la barre d'onglets : retour sur le dernier élément sélectionné
                .let { if (entry != null) it.focusRequester(entry).focusRestorer().focusGroup() else it }
                .verticalScroll(scroll).padding(bottom = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp / 2)) {
                Spacer(Modifier.height(64.dp))
                if (featured.isNotEmpty()) {
                    Carousel(model, featured, ::req, defaultSpec, topRequester,
                        onFocus = { g -> focusedOn("hero:" + g.id, g, null) },
                        onOpen = { g -> if (model.isRunning(g)) model.resumeCurrent(ctx) else openGame(g) })
                }
                // le jeu sélectionné dans les rayons : logo et infos (pas de description sur l'accueil)
                val info = hero
                val infoH by animateDpAsState(if (inRows && info != null) 140.dp else 12.dp, tween(300), label = "ih")
                Box(Modifier.fillMaxWidth().height(infoH).padding(horizontal = 40.dp)) {
                    if (inRows && info != null) HeroInfo(model, info, Modifier.align(Alignment.BottomStart))
                }
                if (games.isEmpty()) {
                    T(error ?: if (loaded) "Aucun jeu disponible." else "Chargement…", Type.title3, Modifier.padding(40.dp), Secondary)
                }
                CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec) {
                    session?.let { s ->
                        val g = model.game(s.recompId)
                        Shelf("Reprendre", "resume", rowTops, listOf(PosterData("resume", s.recompName ?: g?.name ?: "Partie en cours",
                            g?.let { model.client.posterUrl(it) }, "Reprendre la partie", "En cours", Green, heroGame = g) { model.resumeCurrent(ctx) }),
                            ::req, ::focusedOn)
                    }
                    if (live.isNotEmpty()) Shelf("En direct", "live", rowTops, live.map { l -> livePoster(model, l) { onLive(l) } }, ::req, ::focusedOn)
                    val groups = model.groupedGames
                    if (org.jellygames.tv.BuildConfig.HANDHELD && groups.size > 1) {
                        // Retroid : un rayon « Consoles », chaque console a sa page
                        Column(Modifier.fillMaxWidth().onGloballyPositioned { rowTops["consoles"] = it.positionInParent().y.toInt() }) {
                            T("Consoles", Type.title3, Modifier.padding(horizontal = 40.dp), Color.White.copy(alpha = 0.9f))
                            val cstate = rememberLazyListState()
                            LazyRow(state = cstate, contentPadding = PaddingValues(horizontal = 40.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                                itemsIndexed(groups, key = { _, gr -> "console:" + gr.first }) { i, (group, _) ->
                                    ConsoleTile(group, Modifier.focusRequester(req("console:$group")),
                                        onFocus = {
                                            focusedOn("console:$group", null, "consoles")
                                            if (i == 0) scope.launch { cstate.animateScrollToItem(0) }   // revenu au début : collé au bord gauche
                                        }) { onConsole(group) }
                                }
                            }
                        }
                    }
                    for ((group, list) in groups) {
                        val hand = org.jellygames.tv.BuildConfig.HANDHELD
                        val items = (if (hand) list.take(SHELF_LIMIT) else list).map { g -> gamePoster(model, g) { openGame(g) } } +
                            (if (hand) listOf(PosterData("more:$group", "Afficher tout", null, null) { onConsole(group) }) else emptyList())
                        Shelf(group, "grp:$group", rowTops, items, ::req, ::focusedOn,
                            onTitle = if (hand) ({ onConsole(group) }) else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroInfo(model: AppModel, g: Game, modifier: Modifier) {
    var logoFailed by remember(g.id) { mutableStateOf(false) }
    Column(modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val logo = model.client.artUrl(g, "logo")
        if (logo != null && !logoFailed) {
            Artwork(logo, Modifier.heightIn(max = 80.dp).widthIn(max = 240.dp), ContentScale.Fit, 600, 240,
                Alignment.BottomStart) { logoFailed = true }
        } else T(g.name, Type.title2, maxLines = 1)
        T(g.infoLine, Type.headline.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = Secondary, maxLines = 1)
    }
}

@Composable
private fun Shelf(title: String, rowKey: String, rowTops: MutableMap<String, Int>, items: List<PosterData>,
                  req: (String) -> FocusRequester, focusedOn: (String, Game?, String?) -> Unit, onTitle: (() -> Unit)? = null) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().onGloballyPositioned { rowTops[rowKey] = it.positionInParent().y.toInt() }) {
        if (onTitle == null) T(title, Type.title3, Modifier.padding(horizontal = 40.dp), Color.White.copy(alpha = 0.9f))
        // au doigt seulement (à la manette, la tuile « Afficher tout » fait la même chose)
        else Focusable(onTitle, Modifier.padding(horizontal = 32.dp).focusProperties { canFocus = false }) { focused ->
            // le nom (ou le logo) de la console ouvre sa page
            val logo = if (HomeLook.logos) consoleLogo(title) else 0
            Row(Modifier.clip(CircleShape).background(if (focused) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (logo != 0) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(logo), title,
                    Modifier.height(26.dp).widthIn(max = 220.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
                else T(title, Type.title3, color = Color.White.copy(alpha = 0.9f))
                T("›", Type.title3, color = Color.White.copy(alpha = if (focused) 0.9f else 0.5f))
            }
        }
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(items, key = { _, p -> p.key }) { i, p ->
                Poster(p, Modifier.focusRequester(req(p.key))) {
                    focusedOn(p.key, p.heroGame, rowKey)
                    if (i == 0) scope.launch { state.animateScrollToItem(0) }   // revenu au début : collé au bord gauche
                }
            }
        }
    }
}

/**
 * Carrousel : grandes cartes (image, logo, bouton Jouer) avec points de pagination. Avance tout seul
 * toutes les 7 s sans action ; si une carte est sélectionnée, la sélection suit.
 */
@Composable
private fun Carousel(model: AppModel, games: List<Game>, req: (String) -> FocusRequester,
                     defaultSpec: BringIntoViewSpec, topRequester: FocusRequester,
                     onFocus: (Game) -> Unit, onOpen: (Game) -> Unit) {
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    val cardW = cardWidth()
    val state = rememberLazyListState()
    var current by remember { mutableStateOf(0) }
    var inside by remember { mutableStateOf(false) }

    LaunchedEffect(games.map { it.id }) {
        while (true) {
            delay(1000)
            if (games.size < 2 || System.currentTimeMillis() - InputClock.last < 7000) continue
            val next = (current + 1) % games.size
            current = next
            state.animateScrollToItem(next)
            if (inside) runCatching { req("hero:" + games[next].id).requestFocus() }
            InputClock.last = System.currentTimeMillis()
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides CenterSpec) {
            LazyRow(
                state = state,
                contentPadding = PaddingValues(horizontal = (screenW - cardW) / 2, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxWidth().onFocusChanged { inside = it.hasFocus },
            ) {
                itemsIndexed(games, key = { _, g -> g.id }) { i, g ->
                    CarouselCard(model, g, Modifier.focusRequester(req("hero:" + g.id))
                        .onFocusChanged { if (it.isFocused) { current = i; onFocus(g) } }
                        .focusProperties { up = topRequester }) { onOpen(g) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
            games.forEachIndexed { i, _ ->
                val w by animateDpAsState(if (i == current) 15.dp else 5.dp, tween(300), label = "dot")
                Box(Modifier.size(w, 5.dp).background(Color.White.copy(alpha = if (i == current) 0.95f else 0.3f), CircleShape))
            }
        }
    }
}

/** Carte du carrousel : 740 dp sur une TV, plus étroite sur un petit écran (console portable). */
@Composable
private fun cardWidth(): androidx.compose.ui.unit.Dp {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    return minOf(740.dp, w - 120.dp)
}

@Composable
private fun CarouselCard(model: AppModel, g: Game, modifier: Modifier, onClick: () -> Unit) {
    val running = model.isRunning(g)
    var logoFailed by remember(g.id) { mutableStateOf(false) }
    Focusable(onClick, modifier) { focused ->
        val cw = cardWidth()
        Box(Modifier.size(cw, cw * 270 / 740).tvFocus(focused, Shape18, 1.04f).background(Color.Black)) {
            Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize(), widthPx = 1480, heightPx = 540)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                0f to Color.Transparent, 0.55f to Color.Black.copy(alpha = 0.15f), 1f to Color.Black.copy(alpha = 0.75f),
                start = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f),
                end = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY))))
            Column(Modifier.align(Alignment.BottomStart).padding(25.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val logo = model.client.artUrl(g, "logo")
                if (logo != null && !logoFailed) {
                    Artwork(logo, Modifier.heightIn(max = 105.dp).widthIn(max = 280.dp), ContentScale.Fit, 1100, 420,
                        Alignment.BottomStart) { logoFailed = true }
                } else T(g.name, Type.page.copy(fontSize = 30.sp), maxLines = 2)
                Row(
                    Modifier.liquidGlass(CircleShape, 0.8f).padding(horizontal = 13.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(DR.drawable.ic_play_arrow, Color.White, 20.dp)
                    T(if (running) "Reprendre" else "Jouer", Type.headline)
                }
            }
            if (running) Badge("En cours", Green, Modifier.padding(15.dp))
        }
    }
}

