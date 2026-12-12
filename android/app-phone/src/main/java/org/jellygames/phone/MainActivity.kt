package org.jellygames.phone

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jellygames.phone.ui.GlassDialog
import org.jellygames.phone.ui.Icon
import org.jellygames.phone.ui.Inter
import org.jellygames.phone.ui.LocalBarGlass
import org.jellygames.phone.ui.LocalGlass
import org.jellygames.phone.ui.PrimaryButton
import org.jellygames.phone.ui.SecondaryButton
import org.jellygames.phone.ui.Sub
import org.jellygames.phone.ui.barSource
import org.jellygames.phone.ui.liquidGlass
import org.jellygames.phone.ui.rememberGlass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.domain.AppModel
import org.jellygames.phone.ui.AddScreen
import org.jellygames.phone.ui.ConsoleScreen
import org.jellygames.phone.ui.DetailScreen
import org.jellygames.phone.ui.HomeScreen
import org.jellygames.phone.ui.LiveChoice
import org.jellygames.phone.ui.LiveScreen
import org.jellygames.phone.ui.LoginScreen
import org.jellygames.phone.ui.PhoneTheme
import org.jellygames.phone.ui.ProfilesScreen
import org.jellygames.phone.ui.RomScreen
import org.jellygames.phone.ui.SettingsScreen
import org.jellygames.phone.ui.SteamScreen
import org.jellygames.core.domain.R as DR

sealed interface Route {
    data class Detail(val gameId: String) : Route
    data class Console(val group: String) : Route
    data object Steam : Route
    data object Roms : Route
}

/** Lancer une partie : prévient hors Wi-Fi et propose une qualité réduite. */
class Launcher(private val ctx: android.content.Context) {
    var pending by mutableStateOf<(() -> Unit)?>(null)

    fun run(action: () -> Unit) {
        if (!Phone.onMobileData(ctx)) { Phone.lowQualityNext = false; return action() }
        if (!Phone.store.current.value.warnMobile) { Phone.lowQualityNext = true; return action() }
        pending = action
    }
}

class MainActivity : ComponentActivity() {
    private val model get() = AppModel.instance

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // téléphone : portrait pour naviguer ; tablette : libre
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp >= 600) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContent { PhoneTheme { Box(Modifier.fillMaxSize()) { Root(model); org.jellygames.phone.ui.PadWizard() } } }
        model.handleLink(this, intent?.data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.handleLink(this, intent.data)
    }

    override fun onResume() {
        super.onResume()
        model.watchLive(true)
        if (model.screen.value == AppModel.Screen.LIBRARY) lifecycleScope.launch { model.drawFeatured(); model.refresh() }
    }

    override fun onPause() {
        super.onPause()
        model.watchLive(false)
    }

    // « Configurer mes boutons » ouvert depuis les Réglages : la manette répond à l'assistant
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (org.jellygames.core.domain.PadLearn.onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        if (org.jellygames.core.domain.PadLearn.onMotion(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }
}

@Composable
private fun Root(model: AppModel) {
    val screen by model.screen.collectAsState()
    val profiles by model.profiles.collectAsState()
    val glass = rememberGlass()
    when (screen) {
        AppModel.Screen.LOGIN -> CompositionLocalProvider(LocalGlass provides glass) {
            BackHandler(enabled = profiles.isNotEmpty()) { model.switchProfile() }
            LoginScreen(model)
        }
        AppModel.Screen.PROFILES -> CompositionLocalProvider(LocalGlass provides glass) {
            val current by model.profile.collectAsState()
            BackHandler(enabled = current != null) { model.backToLibrary() }
            ProfilesScreen(model)
        }
        AppModel.Screen.LIBRARY -> MainTabs(model)
    }
}

@Composable
private fun MainTabs(model: AppModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf("jeux") }
    val stack = remember { mutableStateListOf<Route>() }
    var liveChoice by remember { mutableStateOf<LiveGame?>(null) }
    val live by model.live.collectAsState()
    val steam by model.steamAccounts.collectAsState()
    val catalog by model.canUseCatalog.collectAsState()
    val openReq by model.openGameRequest.collectAsState()
    val canAdd = catalog || steam?.let { it.accounts.isNotEmpty() || it.canOwn == true } == true
    val launcher = remember { Launcher(ctx) }

    LaunchedEffect(openReq) {
        val id = openReq ?: return@LaunchedEffect
        model.openGameRequest.value = null
        tab = "jeux"; stack.clear(); stack += Route.Detail(id)
    }
    BackHandler(enabled = stack.isNotEmpty() || tab != "jeux") {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = "jeux"
    }

    fun openGame(g: Game) { stack += Route.Detail(g.id) }
    fun play(g: Game) = launcher.run { model.play(ctx, g) }
    fun openLive(l: LiveGame) {
        if (l.isFull) return
        if (l.freePad != null) liveChoice = l else launcher.run { model.join(ctx, l, "watch") }
    }

    val barGlass = rememberGlass()
    val screenGlass = rememberGlass()
    CompositionLocalProvider(LocalBarGlass provides barGlass, LocalGlass provides screenGlass) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // tout l'écran passe sous la barre d'onglets flottante, qui le floute
        Box(Modifier.fillMaxSize().barSource()) {
            when (val r = stack.lastOrNull()) {
                is Route.Detail -> DetailScreen(model, r.gameId, onBack = { stack.removeAt(stack.lastIndex) }, onPlay = ::play,
                    onResume = { launcher.run { model.resumeCurrent(ctx) } })
                is Route.Console -> ConsoleScreen(model, r.group, Phone.store.current.collectAsState().value.homeNames,
                    onBack = { stack.removeAt(stack.lastIndex) }, onOpen = ::openGame)
                Route.Steam -> SteamScreen(model, onBack = { stack.removeAt(stack.lastIndex) })
                Route.Roms -> RomScreen(model, onBack = { stack.removeAt(stack.lastIndex) })
                null -> when (tab) {
                    "live" -> LiveScreen(model, ::openLive)
                    "ajouter" -> AddScreen(model, onSteam = { stack += Route.Steam }, onRoms = { stack += Route.Roms })
                    "reglages" -> SettingsScreen(model)
                    else -> HomeScreen(model, ::openGame, ::openLive, onResume = { launcher.run { model.resumeCurrent(ctx) } },
                        onConsole = { stack += Route.Console(it) })
                }
            }
        }
        if (stack.isEmpty()) TabBar(
            tabs = buildList {
                add(Triple("jeux", "Jeux", DR.drawable.ic_sports_esports))
                add(Triple("live", if (live.isEmpty()) "En direct" else "Direct · ${live.size}", DR.drawable.ic_sensors))
                if (canAdd) add(Triple("ajouter", "Ajouter", DR.drawable.ic_add_circle))
                add(Triple("reglages", "Réglages", DR.drawable.ic_settings))
            },
            selected = tab, onSelect = { k -> stack.clear(); tab = k },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp),
        )
    }
    liveChoice?.let { l -> LiveChoice(l, onDismiss = { liveChoice = null }) { role -> liveChoice = null; launcher.run { model.join(ctx, l, role) } } }
    launcher.pending?.let { go ->
        GlassDialog("Tu n'es pas en Wi-Fi", { launcher.pending = null }, actions = {
            PrimaryButton("Qualité réduite", { launcher.pending = null; Phone.lowQualityNext = true; go() }, Modifier.fillMaxWidth())
            SecondaryButton("Qualité normale", { launcher.pending = null; Phone.lowQualityNext = false; go() }, Modifier.fillMaxWidth())
            SecondaryButton("Annuler", { launcher.pending = null }, Modifier.fillMaxWidth())
        }) {
            Sub("Jouer sur le réseau mobile consomme beaucoup de données (jusqu'à 2 Go par heure en qualité normale). La qualité réduite (720p, 30 images/s) en consomme bien moins et reste fluide.", size = 14)
        }
    }
    }
}

/** Espace laissé en bas des écrans pour la barre d'onglets flottante. */
val BAR_SPACE = 104.dp

/** Barre d'onglets en verre, flottante, en bas : l'onglet choisi est une capsule blanche. */
@Composable
private fun TabBar(tabs: List<Triple<String, String, Int>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    Row(modifier.liquidGlass(CircleShape, 0.9f, dark = true, bar = true).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((k, label, icon) in tabs) {
            val sel = k == selected
            val fg = if (sel) Color.Black else Color.White.copy(alpha = 0.82f)
            Column(
                Modifier.clip(CircleShape).background(if (sel) Color.White else Color.Transparent)
                    .clickable { onSelect(k) }.padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(icon, fg, 21.dp)
                Text(label, color = fg, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}
