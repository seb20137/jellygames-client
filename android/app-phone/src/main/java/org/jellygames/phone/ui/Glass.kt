package org.jellygames.phone.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

/*
 * Liquid Glass, comme les applis TV : l'arrière-plan flouté à travers la forme (Android 12+,
 * RenderEffect), un reflet clair en haut et un liseré lumineux. Plus ancien : verre translucide.
 *
 * Deux calques : LocalGlass = le fond d'un écran (image, dégradé) que flouttent les cartes et les
 * boutons ; LocalBarGlass = tout l'écran, que floute la barre d'onglets flottante.
 */
val LocalGlass = compositionLocalOf<HazeState?> { null }
val LocalBarGlass = compositionLocalOf<HazeState?> { null }

/** Le calque (fond, image) que le verre de l'écran floute. */
fun Modifier.glassSource(): Modifier = composed {
    val st = LocalGlass.current
    if (st != null) hazeSource(st) else this
}

/** Tout l'écran, flouté par la barre d'onglets. */
fun Modifier.barSource(): Modifier = composed {
    val st = LocalBarGlass.current
    if (st != null) hazeSource(st) else this
}

private val GlassBlur = HazeBlurStyle {
    blurRadius(24.dp)
    noiseFactor(0.03f)
    colorEffects(listOf(HazeColorEffect.tint(Color.White.copy(alpha = 0.10f))))
    fallbackColorEffect(HazeColorEffect.tint(Color(0xFF3A3A3C).copy(alpha = 0.72f)))
}

private val DarkGlassBlur = HazeBlurStyle {
    blurRadius(30.dp)
    noiseFactor(0.03f)
    colorEffects(listOf(HazeColorEffect.tint(Color(0xFF101014).copy(alpha = 0.50f))))
    fallbackColorEffect(HazeColorEffect.tint(Color(0xFF1C1C1E).copy(alpha = 0.9f)))
}

val blurSupported = Build.VERSION.SDK_INT >= 31

/** Verre flouté sur le fond de l'écran (ou, avec `bar`, sur tout l'écran). */
fun Modifier.liquidGlass(shape: Shape, strength: Float = 1f, dark: Boolean = false, bar: Boolean = false): Modifier = composed {
    val st = if (bar) LocalBarGlass.current else LocalGlass.current
    this.clip(shape)
        .let {
            if (st != null && blurSupported) it.hazeBlur(HazeInput.Sources(st), if (dark) DarkGlassBlur else GlassBlur)
            else it.background(if (dark) Color(0xFF1C1C1E).copy(alpha = 0.9f) else Color.White.copy(alpha = 0.12f))
        }
        .glassLight(shape, strength)
}

/** Verre sans flou (au-dessus d'une autre fenêtre, de la vidéo…) : teinte, reflet et liseré. */
fun Modifier.glassTint(shape: Shape, strength: Float = 1f, alpha: Float = 0.82f): Modifier =
    this.clip(shape).background(Color(0xFF1C1C1E).copy(alpha = alpha)).glassLight(shape, strength)

/** Reflet et liseré seuls. */
fun Modifier.glassLight(shape: Shape, strength: Float = 1f): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.16f * strength), 0.5f to Color.White.copy(alpha = 0.03f * strength), 1f to Color.Transparent,
    )
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.60f * strength),
        0.3f to Color.White.copy(alpha = 0.14f * strength),
        0.7f to Color.White.copy(alpha = 0.06f * strength),
        1f to Color.White.copy(alpha = 0.32f * strength),
        start = Offset.Zero, end = Offset(size.width, size.height),
    )
    val w = 1.2.dp.toPx()
    onDrawWithContent {
        drawPath(path, sheen)
        drawContent()
        drawPath(path, rim, style = Stroke(w))
    }
}

@Composable
fun rememberGlass(): HazeState = dev.chrisbanes.haze.rememberHazeState()

/**
 * Panneau en verre au-dessus de la vidéo : une SurfaceView ne peut pas être floutée en direct, on
 * floute donc une petite capture de la vidéo (rafraîchie par le lecteur), calée sous le panneau.
 */
@Composable
fun SnapshotGlass(snapshot: Bitmap?, shape: Shape, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    var pos by remember { mutableStateOf(Offset.Zero) }
    val conf = LocalConfiguration.current
    Box(modifier.onGloballyPositioned { pos = it.positionInRoot() }.clip(shape)) {
        Box(Modifier.matchParentSize()) {
            if (snapshot != null) {
                Image(snapshot.asImageBitmap(), null,
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(conf.screenWidthDp.dp, conf.screenHeightDp.dp)
                        .offset { IntOffset(-pos.x.toInt(), -pos.y.toInt()) },
                    contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                Box(Modifier.matchParentSize().background(Color(0xFF1C1C1E).copy(alpha = 0.5f)))
            } else Box(Modifier.matchParentSize().background(Color(0xFF1C1C1E).copy(alpha = 0.9f)))
        }
        Column(Modifier.glassLight(shape), content = content)
    }
}

/** Flou de boîte rapide sur une petite image (la vidéo réduite à 10 %), sans RenderEffect. */
object Blur {
    fun box(src: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = src.width; val h = src.height
        val a = IntArray(w * h); val b = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        repeat(passes) {
            pass(a, b, w, h, radius, true)
            pass(b, a, w, h, radius, false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun pass(input: IntArray, out: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (line in 0 until lines) {
            var rs = 0; var gs = 0; var bs = 0
            fun idx(i: Int): Int { val c = i.coerceIn(0, len - 1); return if (horizontal) line * w + c else c * w + line }
            for (i in -r..r) { val p = input[idx(i)]; rs += p shr 16 and 0xff; gs += p shr 8 and 0xff; bs += p and 0xff }
            val n = 2 * r + 1
            for (i in 0 until len) {
                out[idx(i)] = (0xff shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
                val pOut = input[idx(i - r)]; val pIn = input[idx(i + r + 1)]
                rs += (pIn shr 16 and 0xff) - (pOut shr 16 and 0xff)
                gs += (pIn shr 8 and 0xff) - (pOut shr 8 and 0xff)
                bs += (pIn and 0xff) - (pOut and 0xff)
            }
        }
    }
}
