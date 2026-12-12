package org.jellygames.phone.ui

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.jellygames.phone.touch.Consoles
import org.jellygames.phone.touch.Control
import org.jellygames.phone.touch.TouchLayout
import org.jellygames.phone.touch.TouchPadView

/**
 * Éditeur de disposition, par-dessus le jeu (ou une image du jeu) : déplacer au doigt, pincer pour
 * redimensionner, masquer / afficher, opacité et taille générales, stick flottant, vibration,
 * réinitialiser, partager / importer. Rien n'est enregistré avant « Enregistrer ».
 */
@Composable
fun TouchEditor(
    initial: TouchLayout,
    padType: String?,
    haptics: Boolean,
    gameId: String?,
    gameName: String?,
    startForGame: Boolean,
    onHaptics: (Boolean) -> Unit,
    onSave: (TouchLayout, forGame: Boolean) -> Unit,
    onResetSaved: (forGame: Boolean) -> Unit,
    onClose: () -> Unit,
    /** false : le jeu (vidéo) reste visible derrière l'éditeur. */
    opaque: Boolean = true,
    background: @Composable () -> Unit = {},
) {
    val ctx = LocalContext.current
    var layout by remember { mutableStateOf(initial) }
    var selected by remember { mutableStateOf<String?>(null) }
    var forGame by remember { mutableStateOf(startForGame && gameId != null) }
    var panelOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val view = remember {
        TouchPadView(ctx).apply {
            editMode = true
            this.layout = initial
            this.padType = padType
            this.haptics = false
        }
    }
    var trying by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf("") }
    view.onSelect = { selected = it }
    view.onEdit = { layout = it }
    // « Essayer » : la manette répond comme en jeu, et on voit ce qui partirait au serveur
    view.onState = { b, a -> live = describe(b, a) }
    view.haptics = trying && haptics

    fun set(l: TouchLayout) { layout = l; view.layout = l }

    Box(Modifier.fillMaxSize().background(if (opaque) Color.Black else Color.Transparent)) {
        Box(Modifier.fillMaxSize().glassSource()) {
            background()
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        }
        AndroidView({ view }, Modifier.fillMaxSize())

        // panneau de réglages, repliable, en haut au centre
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(420.dp)
                .let { if (opaque) it.liquidGlass(RoundedCornerShape(24.dp), dark = true) else it.glassTint(RoundedCornerShape(24.dp)) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Disposition · ${Consoles.title(layout.console)}", Modifier.weight(1f), color = Color.White,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                TextButton({ trying = !trying; view.editMode = !trying; live = ""; if (trying) panelOpen = false }) {
                    Text(if (trying) "Modifier" else "Essayer", color = Green)
                }
                TextButton({ panelOpen = !panelOpen }) { Text(if (panelOpen) "Replier" else "Réglages", color = Blue) }
            }
            if (trying) Text(live.ifEmpty { "Appuie sur les boutons : ce qui part au jeu s'affiche ici." }, color = Color.White, fontSize = 13.sp)
            if (!panelOpen && !trying) Sub(selected?.let { id -> layout.elements.firstOrNull { it.id == id }?.control?.title?.let { "« $it » choisi : glisse pour le déplacer, pince pour la taille, Réglages pour le masquer." } }
                ?: "Fais glisser un bouton pour le déplacer, pince pour changer sa taille.", size = 12)
            if (panelOpen && !trying) Column(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val sel = selected?.let { id -> layout.elements.firstOrNull { it.id == id } }
                if (sel == null) {
                    Sub("Touche un bouton pour le choisir, fais-le glisser pour le déplacer, pince pour changer sa taille.", size = 13)
                } else {
                    val title = sel.control?.let { c -> sel.label?.let { "${c.title} ($it)" } ?: c.title } ?: sel.id
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), color = Color(0xFFFFD60A), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Affiché", color = Secondary, fontSize = 13.sp)
                        Switch(sel.visible, { v -> set(layout.replace(sel.copy(visible = v))) }, Modifier.padding(start = 6.dp), colors = glassSwitchColors())
                    }
                    if (sel.control != Control.MENU || sel.visible) LabeledSlider("Taille du bouton", sel.size, 28f, 260f) { v ->
                        set(layout.replace(sel.copy(size = v)))
                    }
                    if (sel.control == Control.MENU) Sub("Le bouton menu peut être masqué : le geste Retour ou Select + Start maintenus ouvrent aussi le menu.", size = 12)
                }
                LabeledSlider("Opacité générale", layout.opacity, 0.15f, 1f) { set(layout.copy(opacity = it)) }
                LabeledSlider("Taille générale", layout.scale, 0.6f, 1.6f) { set(layout.copy(scale = it)) }
                SwitchLine("Stick flottant (apparaît sous le doigt)", layout.floatingStick) { set(layout.copy(floatingStick = it)) }
                SwitchLine("Vibration à l'appui", haptics, onHaptics)
                if (gameId != null) SwitchLine("Seulement pour ${gameName ?: "ce jeu"}", forGame) { forGame = it }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({
                        set(Consoles.default(layout.console).copy(opacity = layout.opacity, scale = layout.scale, floatingStick = layout.floatingStick))
                        onResetSaved(forGame); message = "Disposition par défaut rétablie"
                    }) { Text("Réinitialiser", color = Orange) }
                    TextButton({
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "Ma disposition JellyGames (${Consoles.title(layout.console)}) :\n${layout.export()}")
                        ctx.startActivity(Intent.createChooser(send, "Partager la disposition"))
                    }) { Text("Partager", color = Blue) }
                    TextButton({
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        val imported = TouchLayout.import(text)
                        message = if (imported == null) "Copie d'abord une disposition partagée (jellygames-layout:…)"
                        else { set(Consoles.complete(imported.copy(console = layout.console))); "Disposition importée : enregistre pour la garder" }
                    }) { Text("Coller", color = Blue) }
                }
                message?.let { Sub(it, size = 12, color = Green) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                SecondaryButton("Annuler", onClose, Modifier.weight(1f))
                PrimaryButton("Enregistrer", { onSave(layout, forGame) }, Modifier.weight(1f))
            }
        }
    }
}

private val BUTTON_NAMES = listOf("A", "B", "X", "Y", "L1", "R1", "L2", "R2", "Select", "Start", "L3", "R3", "↑", "↓", "←", "→", "Home")

/** État de la manette en clair : boutons tenus et axes (W3C standard). */
fun describe(b: FloatArray, a: FloatArray): String {
    val held = b.indices.filter { b[it] > 0f }.map { BUTTON_NAMES.getOrElse(it) { "#$it" } }
    val axes = buildList {
        if (a[0] != 0f || a[1] != 0f) add("Stick G %.2f, %.2f".format(java.util.Locale.ROOT, a[0], a[1]))
        if (a[2] != 0f || a[3] != 0f) add("Stick D %.2f, %.2f".format(java.util.Locale.ROOT, a[2], a[3]))
    }
    return (held + axes).joinToString("  ·  ").ifEmpty { "Rien d'appuyé" }
}

@Composable
fun LabeledSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(130.dp), color = Color.White, fontSize = 13.sp)
        Slider(value, onChange, Modifier.weight(1f), valueRange = min..max, colors = glassSliderColors())
    }
}

@Composable
fun SwitchLine(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White, fontSize = 13.sp)
        Switch(value, onChange, colors = glassSwitchColors())
    }
}
