package org.jellygames.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.Log
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.StreamSettings
import org.jellygames.tv.BuildConfig
import org.jellygames.core.domain.R as DR

/** Réglages : stream de départ, manette, compte, journal. */
@Composable
fun SettingsScreen(model: AppModel, top: FocusRequester) {
    val scope = rememberCoroutineScope()
    val p = model.prefs
    val d = StreamSettings.FULL
    var res by remember { mutableStateOf(p.resolution(d.resolution)) }
    var fps by remember { mutableStateOf(p.fps(d.fps)) }
    var br by remember { mutableStateOf(p.bitrate(d.bitrateKbps)) }
    val who by model.profile.collectAsState()
    var stats by remember { mutableStateOf(p.getBool("stats", d.stats)) }
    var showLog by remember { mutableStateOf(false) }
    val user by model.userName.collectAsState()
    val pads = remember { PlayerController.padNames }

    fun <T> next(list: List<T>, cur: T) = list[(list.indexOf(cur) + 1) % list.size]

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 200.dp, end = 200.dp, top = 64.dp, bottom = 40.dp)
            .let { if (org.jellygames.tv.BuildConfig.HANDHELD) it else it.focusProperties { up = top } }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            T("Réglages", Type.page)
            Section("Stream")
            MenuRow("Résolution", DR.drawable.ic_tv, { res = next(listOf("1280x720", "1920x1080", "2560x1440", "3840x2160"), res); p.setResolution(res) },
                Modifier.fillMaxWidth(), res)
            MenuRow("Images par seconde", DR.drawable.ic_monitoring, { fps = next(listOf(30, 60, 90, 120), fps); p.setFps(fps) }, Modifier.fillMaxWidth(), "$fps")
            MenuRow("Débit", DR.drawable.ic_sensors, { br = next(listOf(0, 4000, 8000, 12000, 20000, 30000, 50000), br); p.setBitrate(br) },
                Modifier.fillMaxWidth(), if (br == 0) "Automatique" else "${br / 1000} Mbit/s")
            Note("Appuie pour changer. Réglages de départ : pendant une partie, le menu (Home, Select + Start maintenus, ou Retour sur la télécommande) propose les choix du serveur.")
            Section("Manettes de ${who?.userName ?: "cette personne"}")
            Note("La manette se choisit avant chaque partie (Xbox, PlayStation ou Nintendo) : le serveur donne au jeu les lettres de ta manette. Le choix est retenu pour toi, par modèle de manette.")
            val names = remember { org.jellygames.core.domain.Pads.connected().associate { org.jellygames.core.domain.Pads.model(it) to (it.name ?: "Manette") } }
            val known = who?.pads.orEmpty()
            if (known.isEmpty()) Note("Aucune manette retenue pour l'instant.")
            known.forEach { (m, t) ->
                MenuRow(names[m] ?: m.substringAfterLast(':').ifEmpty { "Manette" }, DR.drawable.ic_sports_esports, {}, Modifier.fillMaxWidth(),
                    org.jellygames.core.stream.SessionControl.padLabel(t))
            }
            if (known.isNotEmpty()) MenuRow("Oublier mes manettes", DR.drawable.ic_close, {
                who?.let { pr -> val upd = pr.copy(pads = emptyMap()); p.upsertProfile(upd); model.profile.value = upd; model.profiles.value = p.profiles() }
            }, Modifier.fillMaxWidth())
            Note(if (pads.isEmpty()) "Aucune manette branchée." else "Branchées : " + pads.joinToString(", "))
            if (BuildConfig.HANDHELD) {
                val pad = remember { org.jellygames.core.domain.Pads.connected().firstOrNull() }
                MenuRow("Configurer mes boutons", DR.drawable.ic_sports_esports, { org.jellygames.core.domain.PadLearn.start(model) },
                    Modifier.fillMaxWidth(), pad?.name ?: "")
                if (pad != null && org.jellygames.core.domain.PadLearn.hasMap(model, pad))
                    MenuRow("Remettre les boutons par défaut", DR.drawable.ic_refresh, { org.jellygames.core.domain.PadLearn.reset(model, pad) }, Modifier.fillMaxWidth())
                Section("Accueil")
                MenuRow("Logos des consoles en titre des rayons", DR.drawable.ic_tv, {
                    HomeLook.logos = !HomeLook.logos; p.putBool("homeLogos", HomeLook.logos)
                }, Modifier.fillMaxWidth(), if (HomeLook.logos) "Oui" else "Non")
                MenuRow("Noms des jeux sous les affiches", DR.drawable.ic_sports_esports, {
                    HomeLook.names = !HomeLook.names; p.putBool("homeNames", HomeLook.names)
                }, Modifier.fillMaxWidth(), if (HomeLook.names) "Oui" else "Non")
                Section("LED des sticks")
                var led by remember { mutableStateOf(org.jellygames.tv.StickLeds.mode) }
                MenuRow("Couleur des LED", DR.drawable.ic_sports_esports, {
                    led = when (led) { "console" -> "game"; "game" -> "off"; else -> "console" }
                    org.jellygames.tv.StickLeds.setMode(p, led)
                }, Modifier.fillMaxWidth(), when (led) { "game" -> "Couleur du jeu en direct"; "off" -> "Mes couleurs"; else -> "Couleur de la console" })
                val diag by org.jellygames.tv.StickLeds.diag.collectAsState()
                MenuRow("Tester les LED (rouge, vert, bleu)", DR.drawable.ic_refresh, { org.jellygames.tv.StickLeds.test() }, Modifier.fillMaxWidth())
                Note("État : $diag")
            }
            Section("Compte")
            MenuRow("Personne", DR.drawable.ic_group, {}, Modifier.fillMaxWidth(), who?.userName ?: (user ?: "—"))
            MenuRow("Serveur", null, {}, Modifier.fillMaxWidth(), who?.server ?: p.server)
            MenuRow("Changer de personne", DR.drawable.ic_group, { model.switchProfile() }, Modifier.fillMaxWidth())
            MenuRow("Ajouter une personne", DR.drawable.ic_add_circle, { model.addPerson() }, Modifier.fillMaxWidth())
            MenuRow("Actualiser", DR.drawable.ic_refresh, { scope.launch { model.refresh() } }, Modifier.fillMaxWidth())
            MenuRow("Oublier ${who?.userName ?: "cette personne"} sur cette TV", DR.drawable.ic_close, { model.logout() }, Modifier.fillMaxWidth(), danger = true)
            Section("Diagnostic")
            MenuRow("Statistiques du stream dans le journal", DR.drawable.ic_monitoring, { stats = !stats; p.putBool("stats", stats) },
                Modifier.fillMaxWidth(), if (stats) "Oui" else "Non")
            MenuRow("Journal de l'app", DR.drawable.ic_forum, { showLog = true }, Modifier.fillMaxWidth())
            MenuRow("Version", null, {}, Modifier.fillMaxWidth(), "JellyGames ${BuildConfig.VERSION_NAME}")
        }
        if (showLog) Dialog(onDismissRequest = { showLog = false }) {
            val f = remember { FocusRequester() }
            val sc = rememberScrollState()
            LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() }; sc.scrollTo(sc.maxValue) }
            Column(Modifier.width(800.dp).background(Color(0xF21C1C1E), RoundedCornerShape(15.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Journal de l'app", Type.title3)
                Box(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(sc)) {
                    T(Log.recent(), Type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
                }
                Pill("Fermer", { showLog = false }, Modifier.focusRequester(f), glass = false)
            }
        }
    }
}

@Composable private fun Section(t: String) = T(t, Type.title3, Modifier.padding(top = 14.dp, bottom = 2.dp))
@Composable private fun Note(t: String) = T(t, Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), Modifier.padding(horizontal = 16.dp), Tertiary)
