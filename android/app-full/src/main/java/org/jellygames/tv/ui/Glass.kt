package org.jellygames.tv.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

/**
 * Liquid Glass : l'arrière-plan flouté à travers la forme (Android 12+, RenderEffect), un reflet
 * clair en haut et un liseré lumineux. Plus ancien : remplissage translucide, sans flou.
 */
val LocalGlass = compositionLocalOf<HazeState?> { null }

/** Le calque (fond, image) que le verre de l'écran floute. */
fun Modifier.glassSource(): Modifier = composed {
    val st = LocalGlass.current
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
    colorEffects(listOf(HazeColorEffect.tint(Color(0xFF101014).copy(alpha = 0.45f))))
    fallbackColorEffect(HazeColorEffect.tint(Color(0xFF1C1C1E).copy(alpha = 0.88f)))
}

val blurSupported = Build.VERSION.SDK_INT >= 31

fun Modifier.liquidGlass(shape: Shape, strength: Float = 1f, dark: Boolean = false): Modifier = composed {
    val st = LocalGlass.current
    this.clip(shape)
        .let {
            if (st != null && blurSupported) it.hazeBlur(HazeInput.Sources(st), if (dark) DarkGlassBlur else GlassBlur)
            else it.background(if (dark) Color(0xFF1C1C1E).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.14f))
        }
        .glassLight(shape, strength)
}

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
