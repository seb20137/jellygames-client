package org.jellygames.phone.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.jellygames.core.domain.R as DR

// Palette tvOS, comme les applis TV : noir, texte blanc, gris ; presque aucune couleur sauf les badges
val Blue = Color(0xFF0A84FF)
val Green = Color(0xFF30D158)
val Red = Color(0xFFFF453A)
val Orange = Color(0xFFFF9F0A)
val Gray = Color(0xFF636366)
val Secondary = Color.White.copy(alpha = 0.72f)
val Tertiary = Color.White.copy(alpha = 0.48f)
val Fill = Color.White.copy(alpha = 0.12f)
val Card = Color(0xFF1C1C1E)

val Inter = FontFamily(
    Font(DR.font.inter_400, FontWeight.Normal),
    Font(DR.font.inter_500, FontWeight.Medium),
    Font(DR.font.inter_600, FontWeight.SemiBold),
    Font(DR.font.inter_700, FontWeight.Bold),
)

private val scheme = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    secondary = Blue, onSecondary = Color.White,
    background = Color.Black, onBackground = Color.White,
    surface = Color(0xFF121214), onSurface = Color.White,
    surfaceVariant = Card, onSurfaceVariant = Secondary,
    surfaceContainer = Color(0xFF161618), surfaceContainerHigh = Card, surfaceContainerHighest = Color(0xFF2C2C2E),
    error = Red,
)

private fun interTypography(): Typography {
    val t = Typography()
    fun TextStyle.inter() = copy(fontFamily = Inter)
    return t.copy(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter(), titleMedium = t.titleMedium.inter(), titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(), bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(), labelSmall = t.labelSmall.inter(),
    )
}

@Composable
fun PhoneTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = interTypography(), content = content)

/** Tablette (ou téléphone en paysage) : grilles et affiches plus larges. */
@Composable
fun isWide(): Boolean = LocalConfiguration.current.screenWidthDp >= 600

/** Image avec fondu (Coil : cache mémoire + disque). */
@Composable
fun Artwork(url: String?, modifier: Modifier, scale: ContentScale = ContentScale.Crop, alignment: Alignment = Alignment.Center,
            onError: (() -> Unit)? = null) {
    if (url == null) { Box(modifier.background(Color.White.copy(alpha = 0.06f))); return }
    val ctx = LocalContext.current
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).crossfade(250).build() }
    AsyncImage(req, null, modifier, contentScale = scale, alignment = alignment, onError = { onError?.invoke() })
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: Int = 28) =
    Text(text, modifier, fontSize = size.sp, fontWeight = FontWeight.Bold, fontFamily = Inter, color = Color.White, maxLines = 2,
        overflow = TextOverflow.Ellipsis, lineHeight = (size * 1.15).sp)

@Composable
fun Sub(text: String, modifier: Modifier = Modifier, color: Color = Secondary, size: Int = 15, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, fontSize = size.sp, fontFamily = Inter, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        lineHeight = (size * 1.35).sp)

@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier.background(color.copy(alpha = 0.9f), CircleShape).padding(horizontal = 7.dp, vertical = 2.5.dp),
        fontSize = 11.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold, color = if (color == Color.White) Color.Black else Color.White, maxLines = 1)

@Composable
fun Icon(@DrawableRes res: Int, tint: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) =
    Image(painterResource(res), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** Appui : l'élément rétrécit un peu, comme sur iOS. */
@Composable
fun Modifier.pressable(src: MutableInteractionSource, scale: Float = 0.96f): Modifier {
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) scale else 1f, spring(dampingRatio = 0.7f, stiffness = 900f), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/** Bouton capsule. Principal : blanc, texte noir. Sinon : verre. */
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, primary: Boolean = false,
         danger: Boolean = false, enabled: Boolean = true, small: Boolean = false, dark: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val fg = when {
        !enabled -> if (primary) Color.Black.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.4f)
        primary && danger -> Color.White
        primary -> Color.Black
        danger -> Red
        else -> Color.White
    }
    Row(
        modifier.pressable(src)
            .let { m ->
                when {
                    primary && danger -> m.clip(CircleShape).background(Red)
                    primary -> m.clip(CircleShape).background(if (enabled) Color.White else Color.White.copy(alpha = 0.5f))
                    else -> m.liquidGlass(CircleShape, 0.8f, dark = dark)
                }
            }
            .clickable(src, null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (small) 14.dp else 20.dp, vertical = if (small) 7.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let { Icon(it, fg, if (small) 16.dp else 20.dp) }
        Text(text, color = fg, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = if (small) 14.sp else 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null,
                  enabled: Boolean = true, danger: Boolean = false) =
    Pill(text, onClick, modifier, icon, primary = true, danger = danger, enabled = enabled)

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null,
                    enabled: Boolean = true, danger: Boolean = false) =
    Pill(text, onClick, modifier, icon, danger = danger, enabled = enabled)

/** Bouton rond en verre avec une icône (à côté de « Jouer »). `label` : lu par TalkBack. */
@Composable
fun RoundGlassButton(@DrawableRes icon: Int, label: String, size: Dp = 48.dp, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(Modifier.size(size).pressable(src, 0.92f).liquidGlass(CircleShape)
        .clickable(src, null, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Icon(icon, Color.White, 22.dp)
    }
}

/** Ligne de menu (menu en jeu, réglages, choix) : capsule en verre clair. */
@Composable
fun MenuRow(text: String, @DrawableRes icon: Int?, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
            value: String? = null, danger: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val fg = if (danger) Red else Color.White
    Row(
        modifier.pressable(src, 0.98f).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
            .clickable(src, null, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let { Icon(it, fg, 19.dp) }
        Text(text, Modifier.weight(1f), color = fg, fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        value?.let { Text(it, color = Secondary, fontFamily = Inter, fontSize = 14.sp, maxLines = 1) }
    }
}

/** Groupe de réglages : titre discret au-dessus d'une carte en verre. */
@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), color = Tertiary, fontFamily = Inter, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp, modifier = Modifier.padding(start = 6.dp))
        Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(20.dp)).padding(vertical = 6.dp), content = content)
    }
}

/** Carte en verre (message vide, élément de liste). */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.liquidGlass(RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)

/** Barre de progression : piste blanche 20 %, remplissage blanc, capsule. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier, height: Dp = 4.dp) {
    val v by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "p")
    Box(modifier.height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceAtLeast(0.001f)).background(Color.White))
    }
}

/** La roue de chargement de tvOS : 12 barres arrondies qui s'estompent, un tour par seconde. */
@Composable
fun Spinner(size: Dp = 28.dp, modifier: Modifier = Modifier) {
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

/** Fond d'écran sombre légèrement coloré, que le verre de l'écran floute. */
@Composable
fun BoxScope.PageBackground(top: Color = Color(0xFF26264A)) {
    Box(Modifier.matchParentSize().glassSource().background(Brush.verticalGradient(listOf(top, Color(0xFF121218), Color.Black))))
    // quelques taches de couleur douces : elles donnent de la matière au verre
    Box(Modifier.matchParentSize().glassSource().background(Brush.radialGradient(
        listOf(Color(0x553A5BFF), Color.Transparent), center = Offset(900f, 300f), radius = 900f)))
}

/** Champ de saisie capsule en verre. */
@Composable
fun GlassField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
               password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, imeAction: ImeAction = ImeAction.Next,
               onDone: () -> Unit = {}) {
    Box(modifier.liquidGlass(CircleShape, 0.7f).padding(horizontal = 18.dp, vertical = 14.dp)) {
        val style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White)
        if (value.isEmpty()) Text(placeholder, style = style.copy(color = Tertiary), maxLines = 1)
        BasicTextField(value, onChange, Modifier.fillMaxWidth(), textStyle = style, singleLine = true, cursorBrush = SolidColor(Color.White),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = imeAction, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }, onSend = { onDone() }))
    }
}

/** Choix entre quelques options : capsule en verre, option choisie en blanc. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.liquidGlass(CircleShape, 0.7f).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Text(o, Modifier.weight(1f).clip(CircleShape).background(if (sel) Color.White else Color.Transparent)
                .clickable { onSelect(i) }.padding(vertical = 10.dp),
                color = if (sel) Color.Black else Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
        }
    }
}

/** Interrupteur à la iOS : piste verte quand il est activé. */
@Composable
fun glassSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White, checkedTrackColor = Green, checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = Color.White, uncheckedTrackColor = Color.White.copy(alpha = 0.16f), uncheckedBorderColor = Color.Transparent,
)

@Composable
fun glassSliderColors() = SliderDefaults.colors(
    thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f),
    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
)

/**
 * Dialogue en verre sombre (une fenêtre à part : pas de flou de l'écran derrière, un verre teinté
 * avec reflet et liseré). `actions` : boutons en bas.
 */
@Composable
fun GlassDialog(title: String, onDismiss: () -> Unit, actions: @Composable ColumnScope.() -> Unit = {},
                content: @Composable ColumnScope.() -> Unit = {}) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().glassTint(RoundedCornerShape(26.dp), alpha = 0.92f).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Color.White, fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp)
            content()
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

/** Petite capsule en verre (puces, filtres). */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(CircleShape).let { if (selected) it.background(Color.White) else it.liquidGlass(CircleShape, 0.6f) }
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        color = if (selected) Color.Black else Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
}
