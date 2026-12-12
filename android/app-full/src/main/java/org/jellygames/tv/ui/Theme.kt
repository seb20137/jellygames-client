package org.jellygames.tv.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.jellygames.core.domain.R as DR

// Palette tvOS : noir, texte blanc, gris ; presque aucune couleur sauf les badges
val Secondary = Color.White.copy(alpha = 0.75f)
val Tertiary = Color.White.copy(alpha = 0.5f)
val Fill = Color.White.copy(alpha = 0.14f)
val Red = Color(0xFFFF453A)
val Green = Color(0xFF30D158)
val Blue = Color(0xFF0A84FF)
val Gray = Color(0xFF636366)

val Inter = FontFamily(
    Font(DR.font.inter_400, FontWeight.Normal),
    Font(DR.font.inter_500, FontWeight.Medium),
    Font(DR.font.inter_600, FontWeight.SemiBold),
    Font(DR.font.inter_700, FontWeight.Bold),
)

/** Styles de texte tvOS convertis (1 pt tvOS = 0,5 dp). */
object Type {
    val page = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = Color.White)
    val title2 = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Color.White)
    val title3 = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Color.White)
    val headline = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Color.White)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, color = Color.White, lineHeight = 20.sp)
    val callout = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, color = Color.White)
    val caption = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = Color.White)
}

@Composable
fun T(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = style.color,
      maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, style = style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Icon(res: Int, tint: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) =
    Image(painterResource(res), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** Image réduite à la taille d'affichage (Coil : cache mémoire + disque). */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop,
            widthPx: Int = 0, heightPx: Int = 0, alignment: Alignment = Alignment.Center, onError: () -> Unit = {}) {
    if (url == null) return
    val ctx = LocalContext.current
    val req = remember(url, widthPx, heightPx) {
        ImageRequest.Builder(ctx).data(url).crossfade(250)
            .apply { if (widthPx > 0) size(widthPx, if (heightPx > 0) heightPx else widthPx) }.build()
    }
    AsyncImage(req, null, modifier, contentScale = scale, alignment = alignment, onError = { onError() })
}

/** Dernière direction de déplacement (pour le léger basculement 3D de l'élément sélectionné). */
val LocalMoveDir = compositionLocalOf { mutableLongStateOf(0L) }

/**
 * Effet de sélection tvOS : l'élément grandit d'environ 8 % (ressort), ombre douce dessous,
 * reflet clair en surimpression et léger basculement 3D dans le sens du déplacement.
 */
@Composable
fun Modifier.tvFocus(focused: Boolean, shape: Shape, scale: Float = 1.08f, shadow: Boolean = true): Modifier {
    val s by animateFloatAsState(if (focused) scale else 1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium), label = "s")
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(250), label = "g")
    val dir = LocalMoveDir.current.longValue
    val tilt by animateFloatAsState(if (focused) (dir.toInt().toFloat() * 3f) else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow), label = "t")
    return this
        .graphicsLayer { scaleX = s; scaleY = s; rotationY = tilt; cameraDistance = 24f * density }
        .drawBehind {
            if (shadow && glow > 0f) {
                val paint = android.graphics.Paint().apply {
                    color = android.graphics.Color.TRANSPARENT
                    setShadowLayer(20.dp.toPx(), 0f, 9.dp.toPx(), Color.Black.copy(alpha = 0.5f * glow).toArgb())
                }
                val r = 12.dp.toPx()
                drawContext.canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint)
            }
        }
        .clip(shape)
        .drawWithContent {
            drawContent()
            if (glow > 0f) {
                // reflet : dégradé blanc 0 → 25 % qui glisse avec le basculement
                val shift = tilt / 3f * size.width * 0.3f
                drawRect(Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.25f * glow), 0.45f to Color.White.copy(alpha = 0.04f * glow), 1f to Color.Transparent,
                    start = Offset(shift, 0f), end = Offset(size.width * 0.7f + shift, size.height),
                ))
            }
        }
}

/** Élément sélectionnable à la télécommande (OK = clic). */
@Composable
fun Focusable(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.(Boolean) -> Unit) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    Box(modifier.clickable(src, null, onClick = onClick)) { content(focused) }
}

/** Bouton capsule translucide ; sélectionné : blanc, texte noir. */
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null, danger: Boolean = false,
         enabled: Boolean = true, style: TextStyle = Type.headline, padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
         glass: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val fg = when { focused -> Color.Black; danger -> Red; !enabled -> Color.White.copy(alpha = 0.45f); else -> Color.White }
    Row(
        modifier
            .tvFocus(focused, CircleShape, 1.05f)
            .let { m -> if (focused) m.background(Color.White, CircleShape) else if (glass) m.liquidGlass(CircleShape, 0.8f) else m.background(Fill, CircleShape) }
            .clickable(src, null, enabled = true) { if (enabled) onClick() }
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let { Icon(it, fg, 20.dp) }
        T(text, style, color = fg, maxLines = 1)
    }
}

/** Ligne de menu (menu pause, réglages) : pleine largeur. */
@Composable
fun MenuRow(text: String, icon: Int?, onClick: () -> Unit, modifier: Modifier = Modifier, value: String = "", danger: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val fg = when { focused -> Color.Black; danger -> Red; else -> Color.White }
    Row(
        modifier
            .tvFocus(focused, CircleShape, 1.03f, shadow = false)
            .background(if (focused) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.10f), CircleShape)
            .clickable(src, null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon?.let { Icon(it, fg, 18.dp) }
        T(text, Type.callout.copy(fontWeight = FontWeight.Medium), Modifier.weight(1f), fg, 1)
        if (value.isNotEmpty()) T(value, Type.callout, color = if (focused) Color.Black.copy(alpha = 0.6f) else Secondary, maxLines = 1)
    }
}

@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    T(text, Type.caption, modifier.background(color.copy(alpha = 0.9f), CircleShape).padding(horizontal = 6.dp, vertical = 2.5.dp))
}

/** La roue de chargement de tvOS : 12 barres arrondies qui s'estompent, un tour par seconde. */
@Composable
fun TvSpinner(size: Dp = 32.dp, modifier: Modifier = Modifier) {
    val t = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { t.longValue = it } }
    Canvas(modifier.size(size)) {
        val head = ((t.longValue * 12 / 1000) % 12).toInt()
        val s = this.size.minDimension
        val w = s * 0.09f; val h = s * 0.28f
        for (i in 0 until 12) {
            val age = (head - i + 12) % 12
            rotate(i * 30f) {
                drawRoundRect(Color.White.copy(alpha = maxOf(0.08f, 1f - age / 13f)),
                    topLeft = Offset(center.x - w / 2, center.y - s * 0.32f - h / 2), size = Size(w, h), cornerRadius = CornerRadius(w / 2))
            }
        }
    }
}

/** Barre de progression : piste blanche 20 %, remplissage blanc, capsule. */
@Composable
fun ProgressCapsule(value: Float, modifier: Modifier = Modifier) {
    val v by animateFloatAsState(value.coerceIn(0f, 100f) / 100f, tween(400), label = "p")
    Box(modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceAtLeast(0.001f)).background(Color.White))
    }
}

/** Fond plein écran qui suit la sélection, avec les dégradés tvOS. */
@Composable
fun BoxScope.Scrims(vertical: Boolean = true, horizontal: Boolean = true) {
    if (vertical) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.15f), 0.55f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black.copy(alpha = 0.95f))))
    if (horizontal) Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
        0f to Color.Black.copy(alpha = 0.65f), 0.5f to Color.Transparent)))
}

val Shape18 = RoundedCornerShape(18.dp)
val Shape9 = RoundedCornerShape(9.dp)
