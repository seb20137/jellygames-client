package org.jellygames.tv.ui

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jellygames.core.api.Game
import org.jellygames.core.domain.AppModel

/** Nombre d'affiches par rayon sur l'accueil (Retroid) avant la tuile « Afficher tout ». */
const val SHELF_LIMIT = 7

/**
 * Réglages d'affichage de l'accueil (Retroid) : logos des consoles au lieu de leur nom en titre de
 * rayon, et noms des jeux sous les affiches. Lus depuis les préférences au démarrage.
 */
object HomeLook {
    var logos by androidx.compose.runtime.mutableStateOf(true)
    var names by androidx.compose.runtime.mutableStateOf(true)
    fun load(p: org.jellygames.core.api.Prefs) { logos = p.getBool("homeLogos", true); names = p.getBool("homeNames", true) }
}

/** Clé de la console d'après son nom (« Nintendo 64 » → n64), null si inconnue (Steam, PC…). */
fun consoleKey(group: String): String? {
    val g = group.lowercase()
    return when {
        "64" in g -> "n64"
        "gamecube" in g -> "gamecube"
        "wii u" in g -> "wiiu"
        "wii" in g -> "wii"
        "switch 2" in g -> "switch2"
        "switch" in g -> "switch"
        "game boy" in g -> "gba"
        "3ds" in g -> "n3ds"
        "ds" in g -> "ds"
        "playstation 3" in g -> "ps3"
        "playstation 2" in g -> "ps2"
        "psp" in g -> "psp"
        "playstation" in g -> "ps1"
        "dreamcast" in g -> "dreamcast"
        "xbox" in g -> "xbox"
        "steam" in g -> "steam"
        "nes" in g || "nintendo" in g -> "nes"
        else -> null
    }
}

/** Dégradé vif de chaque console (tuiles, fond de la page) : deux couleurs proches, en diagonale. */
fun consoleGradient(group: String): List<Color> = when (consoleKey(group)) {
    "n64" -> listOf(Color(0xFF3D7BFF), Color(0xFF1B3FB5))
    "gamecube" -> listOf(Color(0xFF9B6BFF), Color(0xFF5B2FD0))
    "wii" -> listOf(Color(0xFF5AD1FF), Color(0xFF1E8BE0))
    "wiiu" -> listOf(Color(0xFF2EE6D6), Color(0xFF0098C7))
    "switch", "switch2" -> listOf(Color(0xFFFF5A5F), Color(0xFFD0102C))
    "gba" -> listOf(Color(0xFFFFD43B), Color(0xFFFF8A00))
    "n3ds" -> listOf(Color(0xFFFF8A65), Color(0xFFE5395B))
    "ds" -> listOf(Color(0xFFE77BFF), Color(0xFF9B30D9))
    "ps1" -> listOf(Color(0xFFB0B7C3), Color(0xFF5F6878))
    "ps2" -> listOf(Color(0xFF4F6BFF), Color(0xFF1A2A8F))
    "ps3" -> listOf(Color(0xFF6E7F99), Color(0xFF263042))
    "psp" -> listOf(Color(0xFF00C6FF), Color(0xFF0061D6))
    "dreamcast" -> listOf(Color(0xFFFFB347), Color(0xFFFF6A00))
    "xbox" -> listOf(Color(0xFF7FE36B), Color(0xFF0E9F2E))
    "steam" -> listOf(Color(0xFF3A8DDE), Color(0xFF16213A))
    "nes" -> listOf(Color(0xFFFF6B6B), Color(0xFFB0102C))
    else -> listOf(Color(0xFF8E9AAF), Color(0xFF3A3F4B))
}

fun consoleColor(group: String): Color = consoleGradient(group).last()

/** Photo de la console (domaine public, Wikimedia Commons, Evan-Amos), seulement dans l'appli Retroid ; 0 si aucune. */
@Composable
fun consolePhoto(group: String): Int {
    val ctx = LocalContext.current
    val key = (consoleKey(group) ?: return 0).let { if (it == "switch2") "switch" else it }
    return remember(key) { ctx.resources.getIdentifier("console_$key", "drawable", ctx.packageName) }
}

/** Logo de la console en blanc (domaine public, Wikimedia Commons), seulement dans l'appli Retroid ; 0 si aucun. */
@Composable
fun consoleLogo(group: String): Int {
    val ctx = LocalContext.current
    val key = consoleKey(group) ?: return 0
    return remember(key) { ctx.resources.getIdentifier("logo_$key", "drawable", ctx.packageName) }
}

/**
 * Tuile d'une console (rayon « Consoles » de l'accueil) : son logo blanc sur son dégradé, avec un
 * reflet de verre (lumière en haut à gauche, liseré clair), sans texte.
 */
@Composable
fun ConsoleTile(group: String, modifier: Modifier = Modifier, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    val logo = consoleLogo(group)
    val colors = consoleGradient(group)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    Focusable(onClick, modifier.onFocusChanged {
        if (it.isFocused) {
            onFocus()
            // les sticks de la Retroid prennent les couleurs de la console
            org.jellygames.tv.StickLeds.set(colors.first().toArgb(), colors.last().toArgb())
        }
    }) { focused ->
        Box(Modifier.size(200.dp, 112.dp).tvFocus(focused, shape, 1.07f)
            .background(Brush.linearGradient(colors), shape)
            .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(60f, 20f), radius = 420f), shape)
            .glassLight(shape, 0.9f),
            contentAlignment = Alignment.Center) {
            if (logo != 0) Image(painterResource(logo), group, Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
                contentScale = ContentScale.Fit)
            else T(group, Type.title3, Modifier.padding(10.dp), maxLines = 2)
        }
    }
}

/**
 * Page d'une console : la photo de la console en fond flou ; en passant sur un jeu, l'image de ce
 * jeu prend le fond. Tous les jeux de la console en grille.
 */
@Composable
fun ConsoleScreen(model: AppModel, group: String, openGame: (Game) -> Unit) {
    val all by model.games.collectAsState()
    val games = remember(all, group) {
        all.filter { it.group == group }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    var hero by remember { mutableStateOf<Game?>(null) }
    // à l'arrivée, la photo de la console reste : le fond ne suit qu'à partir du premier déplacement
    var firstFocus by remember { mutableStateOf(true) }
    val photo = consolePhoto(group)
    val first = remember { FocusRequester() }
    val grad = consoleGradient(group)
    LaunchedEffect(group) { org.jellygames.tv.StickLeds.set(grad.first().toArgb(), grad.last().toArgb()) }
    LaunchedEffect(group) { delay(150); runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(hero, transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(350)) }, label = "bg") { g ->
            Box(Modifier.fillMaxSize()) {
                if (g != null) {
                    Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize(), widthPx = 1280, heightPx = 720)
                    Box(Modifier.matchParentSize()) { Scrims() }
                } else if (photo != 0) {
                    Box(Modifier.matchParentSize().background(Brush.linearGradient(consoleGradient(group))))
                    Image(painterResource(photo), null,
                        Modifier.fillMaxSize().let { if (Build.VERSION.SDK_INT >= 31) it.blur(22.dp) else it },
                        contentScale = ContentScale.Crop)
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)))
                } else {
                    Box(Modifier.matchParentSize().background(Brush.linearGradient(consoleGradient(group))))
                }
            }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(190.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 64.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    val logo = consoleLogo(group)
                    if (logo != 0) Image(painterResource(logo), group, Modifier.size(220.dp, 56.dp), contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart)
                    else T(group, Type.page)
                }
            }
            items(games, key = { it.id }) { g ->
                Poster(gamePoster(model, g) { openGame(g) },
                    if (g.id == games.firstOrNull()?.id) Modifier.focusRequester(first) else Modifier, width = 190.dp) { if (firstFocus) firstFocus = false else hero = g }
            }
        }
    }
}

/**
 * Assistant « Configurer mes boutons » : par-dessus l'écran, une étape par bouton. Les boutons
 * « Passer » et « Annuler » se touchent (la manette sert à répondre).
 */
@Composable
fun PadWizard() {
    val step by org.jellygames.core.domain.PadLearn.step.collectAsState()
    val done by org.jellygames.core.domain.PadLearn.done.collectAsState()
    val name by org.jellygames.core.domain.PadLearn.padName.collectAsState()
    if (step == null && done == null) return
    // un calque dans la page (pas une fenêtre de dialogue) : les appuis de la manette passent par
    // l'activité, donc par l'assistant ; les touchers ne traversent pas
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }, contentAlignment = Alignment.Center) {
        Column(Modifier.background(Color(0xF21C1C1E), androidx.compose.foundation.shape.RoundedCornerShape(17.dp)).padding(24.dp)
            .width(460.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Configurer mes boutons", Type.title3)
            if (name.isNotEmpty()) T(name, Type.callout, color = Secondary)
            val i = step
            if (i != null) {
                val steps = org.jellygames.core.domain.PadLearn.STEPS
                T("Appuie sur ${steps[i].label}", Type.headline)
                ProgressCapsule((i + 1) * 100f / steps.size, Modifier.fillMaxWidth().height(4.dp))
                T("Étape ${i + 1} sur ${steps.size}. Retenu pour toi et pour ce modèle de manette.", Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Passer", { org.jellygames.core.domain.PadLearn.skip() }, glass = false)
                    Pill("Annuler", { org.jellygames.core.domain.PadLearn.cancel() }, glass = false)
                }
            } else {
                T(done ?: "", Type.body)
                Pill("OK", { org.jellygames.core.domain.PadLearn.cancel() }, glass = false)
            }
        }
    }
}
