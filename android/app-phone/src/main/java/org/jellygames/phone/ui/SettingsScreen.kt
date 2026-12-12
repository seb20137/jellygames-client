package org.jellygames.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.Pads
import org.jellygames.core.stream.GamepadBridge
import org.jellygames.phone.BAR_SPACE
import org.jellygames.phone.LayoutEditorActivity
import org.jellygames.phone.Phone
import org.jellygames.phone.store.Quality
import org.jellygames.phone.touch.Consoles
import org.jellygames.core.domain.R as DR

/** Réglages : qualité (Wi-Fi / réseau mobile), manettes, contrôles tactiles par console, profil, déconnexion. */
@Composable
fun SettingsScreen(model: AppModel) {
    val ctx = LocalContext.current
    val store = Phone.store
    val p by store.current.collectAsState()
    val sync by store.syncState.collectAsState()
    val user by model.userName.collectAsState()
    val profile by model.profile.collectAsState()
    var pads by remember { mutableStateOf(GamepadBridge.detected()) }
    var confirmLogout by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { pads = GamepadBridge.detected() }

    fun cycle(list: List<String>, cur: String) = list[(list.indexOf(cur) + 1).mod(list.size)]

    Box(Modifier.fillMaxSize()) {
        PageBackground(Color(0xFF2A2A30))
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Title("Réglages", Modifier.padding(top = 16.dp), size = 32)

            Section("Profil") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(user ?: "Moi", color = Color.White, fontFamily = Inter, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        profile?.let { Sub(it.host, size = 13) }
                    }
                    Pill("Changer", { model.switchProfile() }, icon = DR.drawable.ic_group, small = true)
                }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sub(sync ?: "Réglages enregistrés sur ce téléphone", Modifier.weight(1f), size = 13)
                    Pill("Synchroniser", { store.syncNow() }, icon = DR.drawable.ic_sync, small = true)
                }
            }

            Section("Manette") {
                Line("Manette préférée", padLabel(p.padType)) {
                    store.update { it.copy(padType = cycle(listOf("xbox", "playstation", "nintendo"), it.padType)) }
                }
                Sub("Libellés des boutons tactiles, et manette annoncée au jeu quand aucune manette n'est branchée.",
                    Modifier.padding(horizontal = 18.dp, vertical = 4.dp), size = 12)
                Toggle("Masquer les contrôles tactiles quand une manette est branchée", p.autoHide) { v -> store.update { it.copy(autoHide = v) } }
                // l'assistant de l'appli Retroid : chaque bouton appris par sa position, pour cette personne et ce modèle
                val pad = remember(pads) { Pads.connected().firstOrNull() }
                MenuRow("Configurer mes boutons", DR.drawable.ic_sports_esports, { org.jellygames.core.domain.PadLearn.start(model) },
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), value = pad?.name ?: "Branche une manette")
                if (pad != null && org.jellygames.core.domain.PadLearn.hasMap(model, pad))
                    MenuRow("Remettre les boutons par défaut", DR.drawable.ic_refresh, { org.jellygames.core.domain.PadLearn.reset(model, pad); pads = GamepadBridge.detected() },
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp))
                Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Manettes détectées", color = Color.White, fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    if (pads.isEmpty()) Sub("Aucune. Appaire ta manette en Bluetooth dans les réglages du téléphone.", size = 13)
                    pads.forEach { Sub("🎮 $it", size = 13) }
                    val remembered = profile?.pads.orEmpty()
                    if (remembered.isNotEmpty()) Sub("Manettes déjà utilisées par ${user ?: "toi"} : " +
                        remembered.entries.joinToString { (m, t) -> "${m.substringAfterLast(':')} (${padLabel(Pads.uiType(t) ?: t)})" }, size = 12)
                }
            }

            Section("Accueil") {
                Toggle("Logos des consoles en titre des rayons", p.homeLogos) { v -> store.update { it.copy(homeLogos = v) } }
                Toggle("Noms des jeux sous les affiches", p.homeNames) { v -> store.update { it.copy(homeNames = v) } }
            }

            Section("Contrôles tactiles") {
                Toggle("Vibration à l'appui", p.haptics) { v -> store.update { it.copy(haptics = v) } }
                Sub("Modifier la disposition d'une console (déplacer, redimensionner, masquer). Depuis la page d'un jeu ou le menu en jeu, tu peux aussi en faire une rien que pour ce jeu.",
                    Modifier.padding(horizontal = 18.dp, vertical = 6.dp), size = 12)
                Consoles.ALL.forEach { c ->
                    MenuRow(c.title, DR.drawable.ic_sports_esports, { LayoutEditorActivity.open(ctx, c.key) },
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), value = if (p.layouts.containsKey(c.key)) "Personnalisée" else "Par défaut")
                }
                val perGame = p.layouts.keys.count { it.startsWith("game:") }
                if (perGame > 0) Sub("$perGame disposition${if (perGame > 1) "s" else ""} propre${if (perGame > 1) "s" else ""} à un jeu.", Modifier.padding(horizontal = 18.dp, vertical = 6.dp), size = 12)
            }

            Section("Qualité d'image au démarrage") {
                Sub("EN WI-FI", Modifier.padding(start = 18.dp, top = 6.dp), color = Tertiary, size = 11)
                QualityLines(p.wifi) { q -> store.update { it.copy(wifi = q) } }
                Sub("SUR LE RÉSEAU MOBILE (QUALITÉ RÉDUITE)", Modifier.padding(start = 18.dp, top = 10.dp), color = Tertiary, size = 11)
                QualityLines(p.mobile) { q -> store.update { it.copy(mobile = q) } }
                Toggle("Prévenir avant de jouer hors Wi-Fi", p.warnMobile) { v -> store.update { it.copy(warnMobile = v) } }
            }

            Section("Compte") {
                MenuRow("Se déconnecter", DR.drawable.ic_power_settings_new, { confirmLogout = true },
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), danger = true)
            }
            Sub("JellyGames pour téléphone ${model.config.version} · ${model.prefs.server}", color = Tertiary, size = 12)
            Box(Modifier.height(BAR_SPACE))
        }
    }

    if (confirmLogout) GlassDialog("Se déconnecter ?", { confirmLogout = false }, actions = {
        PrimaryButton("Se déconnecter", { confirmLogout = false; model.logout() }, Modifier.fillMaxWidth(), danger = true)
        SecondaryButton("Annuler", { confirmLogout = false }, Modifier.fillMaxWidth())
    }) {
        Sub("${user ?: "Ce compte"} est retiré de ce téléphone. Les réglages enregistrés sur le serveur seront retrouvés à la prochaine connexion.", size = 14)
    }
}

private fun padLabel(t: String) = when (t) { "playstation" -> "PlayStation"; "nintendo" -> "Nintendo"; "keyboard" -> "Clavier / souris"; else -> "Xbox" }

@Composable
private fun QualityLines(q: Quality, onChange: (Quality) -> Unit) {
    fun <T> next(list: List<T>, cur: T) = list[(list.indexOf(cur) + 1).mod(list.size)]
    Line("Résolution", Quality.resLabel(q.resolution)) { onChange(q.copy(resolution = next(Quality.RESOLUTIONS.map { it.first }, q.resolution))) }
    Line("Images par seconde", "${q.fps}") { onChange(q.copy(fps = next(Quality.FPS, q.fps))) }
    Line("Débit", Quality.brLabel(q.bitrate)) { onChange(q.copy(bitrate = next(Quality.BITRATES, q.bitrate))) }
}

@Composable
private fun Line(label: String, value: String, onClick: () -> Unit) =
    MenuRow(label, null, onClick, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), value = "$value  ›")

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 10.dp), color = Color.White, fontFamily = Inter, fontSize = 15.sp)
        Switch(value, onChange, colors = glassSwitchColors())
    }
}
