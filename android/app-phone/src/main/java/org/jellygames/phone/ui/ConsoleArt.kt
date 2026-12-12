package org.jellygames.phone.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellygames.core.api.Game
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.R as DR

/*
 * Les consoles, comme dans l'appli Retroid : un dégradé vif par console, son logo en blanc et sa
 * photo (domaine public, Wikimedia Commons ; crédits dans le README Android).
 */

/** Nombre d'affiches par rayon sur l'accueil avant la tuile « Afficher tout ». */
const val SHELF_LIMIT = 7

/** Clé de la console d'après son nom (« Nintendo 64 » → n64), null si inconnue (PC…). */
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

/** Photo de la console ; 0 si aucune. */
@Composable
fun consolePhoto(group: String): Int {
    val ctx = LocalContext.current
    val key = (consoleKey(group) ?: return 0).let { if (it == "switch2") "switch" else it }
    return remember(key) { ctx.resources.getIdentifier("console_$key", "drawable", ctx.packageName) }
}

/** Logo de la console en blanc ; 0 si aucun. */
@Composable
fun consoleLogo(group: String): Int {
    val ctx = LocalContext.current
    val key = consoleKey(group) ?: return 0
    return remember(key) { ctx.resources.getIdentifier("logo_$key", "drawable", ctx.packageName) }
}

/** Tuile d'une console (rayon « Consoles ») : son logo blanc sur son dégradé, avec un reflet de verre. */
@Composable
fun ConsoleTile(group: String, width: Dp, onClick: () -> Unit) {
    val logo = consoleLogo(group)
    val shape = RoundedCornerShape(18.dp)
    val src = remember { MutableInteractionSource() }
    Box(Modifier.size(width, width * 0.56f).pressable(src, 0.95f).clip(shape)
        .background(Brush.linearGradient(consoleGradient(group)))
        .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), center = Offset(60f, 20f), radius = 420f))
        .glassLight(shape, 0.9f)
        .clickable(src, null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        if (logo != 0) Image(painterResource(logo), group, Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 24.dp), contentScale = ContentScale.Fit)
        else Text(group, Modifier.padding(10.dp), color = Color.White, fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2)
    }
}

/** Tuile « Afficher tout » au bout d'un rayon : verre aux couleurs de la console. */
@Composable
fun ShowAllTile(group: String, width: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val src = remember { MutableInteractionSource() }
    val c = consoleGradient(group)
    Column(Modifier.size(width, width * 9f / 16f).pressable(src, 0.95f).clip(shape)
        .background(Brush.linearGradient(listOf(c.first().copy(alpha = 0.45f), c.last().copy(alpha = 0.25f))))
        .glassLight(shape, 0.7f).clickable(src, null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Afficher tout", color = Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text("›", color = Color.White.copy(alpha = 0.8f), fontFamily = Inter, fontSize = 24.sp)
    }
}

/** Titre d'un rayon de console : son logo (réglage) ou son nom, et « › » pour ouvrir sa page. */
@Composable
fun ConsoleTitle(group: String, count: Int, logos: Boolean, onClick: () -> Unit) {
    val logo = if (logos) consoleLogo(group) else 0
    Row(Modifier.padding(horizontal = 10.dp).clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (logo != 0) Image(painterResource(logo), group, Modifier.height(24.dp).widthIn(max = 200.dp), contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart)
        else Text("$group · $count", color = Color.White, fontFamily = Inter, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text("›", color = Secondary, fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Page d'une console : sa photo floutée en fond (sinon son dégradé), son logo en tête, tous ses jeux
 * en grille. En touchant un jeu, son image prend le fond un instant avant d'ouvrir sa page.
 */
@Composable
fun ConsoleScreen(model: AppModel, group: String, names: Boolean, onBack: () -> Unit, onOpen: (Game) -> Unit) {
    val games by model.games.collectAsState()
    val session by model.currentSession.collectAsState()
    val list = remember(games, group) {
        games.filter { it.group == group }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    val photo = consolePhoto(group)
    val logo = consoleLogo(group)
    var hero by remember { mutableStateOf<Game?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(hero, Modifier.fillMaxSize().glassSource(),
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(350)) }, label = "bg") { g ->
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(consoleGradient(group))))
                when {
                    g != null -> Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize().let { if (blurSupported) it.blur(24.dp) else it })
                    photo != 0 -> Image(painterResource(photo), null, Modifier.fillMaxSize().let { if (blurSupported) it.blur(22.dp) else it },
                        contentScale = ContentScale.Crop)
                }
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.85f)))))
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(42.dp).liquidGlass(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(DR.drawable.ic_chevron_left, Color.White, 24.dp)
                }
                if (logo != 0) Image(painterResource(logo), group, Modifier.height(34.dp).widthIn(max = 220.dp), contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart)
                else Text(group, color = Color.White, fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${list.size} jeu${if (list.size > 1) "x" else ""}", color = Secondary, fontFamily = Inter, fontSize = 14.sp)
            }
            LazyVerticalGrid(GridCells.Adaptive(if (isWide()) 220.dp else 150.dp), Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(2.dp)) }
                items(list, key = { it.id }) { g ->
                    val (badge, color) = badgeOf(g, session?.recompId == g.id)
                    Poster(model, g, g.name, badge, color, null, g.install?.text, showName = names) { hero = g; onOpen(g) }
                }
            }
        }
    }
}
