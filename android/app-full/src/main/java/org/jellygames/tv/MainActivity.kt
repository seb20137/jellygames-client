package org.jellygames.tv

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.domain.AppModel
import org.jellygames.tv.ui.AddScreen
import org.jellygames.tv.ui.DetailScreen
import org.jellygames.tv.ui.Icon
import org.jellygames.tv.ui.LiveChoice
import org.jellygames.tv.ui.LiveScreen
import org.jellygames.tv.ui.LocalGlass
import org.jellygames.tv.ui.LocalMoveDir
import org.jellygames.tv.ui.LoginScreen
import org.jellygames.tv.ui.ProfilesScreen
import org.jellygames.tv.ui.RomScreen
import org.jellygames.tv.ui.SettingsScreen
import org.jellygames.tv.ui.SteamScreen
import org.jellygames.tv.ui.T
import org.jellygames.tv.ui.Type
import org.jellygames.tv.ui.liquidGlass
import org.jellygames.tv.ui.rememberGlass
import org.jellygames.tv.ui.tvFocus
import org.jellygames.core.domain.R as DR

/** Dernière action de l'utilisateur (le carrousel avance seul après 7 s de calme). */
object InputClock { @Volatile var last = System.currentTimeMillis() }

sealed interface Route {
    data class Detail(val gameId: String) : Route
    data object Steam : Route
    data object Roms : Route
    data class Console(val group: String) : Route
}

class MainActivity : ComponentActivity() {
    private val model get() = AppModel.instance
    private val moveDir = androidx.compose.runtime.mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.jellygames.tv.ui.HomeLook.load(model.prefs)
        org.jellygames.tv.StickLeds.load(model.prefs)
        setContent {
            CompositionLocalProvider(LocalMoveDir provides moveDir) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { Root(model); org.jellygames.tv.ui.PadWizard() }
            }
        }
        model.handleLink(this, intent?.data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.handleLink(this, intent.data)
    }

    override fun onResume() {
        super.onResume()
        model.watchLive(true)
        if (model.screen.value == AppModel.Screen.LIBRARY) lifecycleScope.launch {
            model.drawFeatured()
            model.refresh()
        }
    }

    override fun onPause() {
        super.onPause()
        model.watchLive(false)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) SingletonImageLoader.get(this).memoryCache?.trimToSize(0)
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        if (org.jellygames.core.domain.PadLearn.onMotion(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchKeyEvent(e0: KeyEvent): Boolean {
        if (org.jellygames.core.domain.PadLearn.onKey(e0)) return true
        // manette Nintendo par position : A (à droite) valide, B (en bas) revient
        val event = org.jellygames.core.domain.Pads.translate(e0, model.lastPadType)
        InputClock.last = System.currentTimeMillis()
        if (event.action == KeyEvent.ACTION_DOWN) when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveDir.longValue = -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveDir.longValue = 1
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> moveDir.longValue = 0
        }
        // Échap d'un clavier = Retour
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_BACK, event.repeatCount))
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
private fun Root(model: AppModel) {
    val screen by model.screen.collectAsState()
    val profiles by model.profiles.collectAsState()
    when (screen) {
        AppModel.Screen.LOGIN -> {
            // « Ajouter une personne » : Retour revient à « Qui joue ? »
            BackHandler(enabled = profiles.isNotEmpty()) { model.switchProfile() }
            LoginScreen(model)
        }
        AppModel.Screen.PROFILES -> {
            val current by model.profile.collectAsState()
            BackHandler(enabled = current != null) { model.backToLibrary() }
            ProfilesScreen(model)
        }
        AppModel.Screen.LIBRARY -> MainTabs(model)
    }
}

@Composable
private fun MainTabs(model: AppModel) {
    var tab by remember { mutableStateOf("jeux") }
    val stack = remember { mutableStateListOf<Route>() }
    var homeFocus by remember { mutableStateOf<String?>(null) }
    var liveChoice by remember { mutableStateOf<LiveGame?>(null) }
    val live by model.live.collectAsState()
    val steam by model.steamAccounts.collectAsState()
    val catalog by model.canUseCatalog.collectAsState()
    val openReq by model.openGameRequest.collectAsState()
    val tabRequester = remember { FocusRequester() }
    val homeEntry = remember { FocusRequester() }
    val glass = rememberGlass()
    val canAdd = catalog || steam?.let { it.accounts.isNotEmpty() || it.canOwn == true } == true
    val ctx = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(openReq) {
        val id = openReq ?: return@LaunchedEffect
        model.openGameRequest.value = null
        tab = "jeux"; stack.clear(); stack += Route.Detail(id)
    }

    BackHandler(enabled = stack.isNotEmpty() || tab != "jeux") {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = "jeux"
    }

    fun openGame(g: Game) { stack += Route.Detail(g.id) }
    fun openLive(l: LiveGame) {
        if (l.isFull) return
        if (l.freePad != null) liveChoice = l else model.join(ctx, l, "watch")
    }

    CompositionLocalProvider(LocalGlass provides glass) {
        Box(Modifier.fillMaxSize()) {
            // Retroid : flèche bas depuis la barre d'onglets = retour dans la page, sur le dernier élément sélectionné
            Box(Modifier.fillMaxSize().let {
                if (org.jellygames.tv.BuildConfig.HANDHELD) it.focusRequester(homeEntry).focusRestorer().focusGroup() else it
            }) {
            when (val r = stack.lastOrNull()) {
                is Route.Detail -> DetailScreen(model, r.gameId)
                is Route.Console -> org.jellygames.tv.ui.ConsoleScreen(model, r.group, ::openGame)
                Route.Steam -> SteamScreen(model)
                Route.Roms -> RomScreen(model)
                null -> when (tab) {
                    "live" -> LiveScreen(model, ::openLive, tabRequester)
                    "ajouter" -> AddScreen(model, onSteam = { stack += Route.Steam }, onRoms = { stack += Route.Roms }, tabRequester)
                    "reglages" -> SettingsScreen(model, tabRequester)
                    else -> org.jellygames.tv.ui.HomeScreen(model, homeFocus, { homeFocus = it }, ::openGame, ::openLive, tabRequester, { g -> stack += Route.Console(g) },
                        null)
                }
            }
            }
            if (stack.isEmpty() || stack.last() is Route.Detail || stack.last() is Route.Console) {
                TabBar(
                    tabs = buildList {
                        add(Triple("jeux", "Jeux", DR.drawable.ic_sports_esports))
                        add(Triple("live", if (live.isEmpty()) "En direct" else "En direct · ${live.size}", DR.drawable.ic_sensors))
                        if (canAdd) add(Triple("ajouter", "Ajouter", DR.drawable.ic_add_circle))
                        add(Triple("reglages", "Réglages", DR.drawable.ic_settings))
                    },
                    selected = tab, requester = tabRequester, who = model.userName.collectAsState().value ?: "Moi",
                    onWho = { model.switchProfile() },
                    onSelect = { k -> if (k != tab || stack.isNotEmpty()) { stack.clear(); if (k != "jeux") homeFocus = null; tab = k } },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                        .let { if (org.jellygames.tv.BuildConfig.HANDHELD) it.focusProperties { down = homeEntry } else it },
                )
            }
            liveChoice?.let { l -> LiveChoice(l, onDismiss = { liveChoice = null }) { role -> liveChoice = null; model.join(ctx, l, role) } }
        }
    }
}

/** Barre d'onglets en verre, en haut : se déplacer sur un onglet l'ouvre (comme sur tvOS). */
@Composable
private fun TabBar(tabs: List<Triple<String, String, Int>>, selected: String, requester: FocusRequester,
                   who: String, onWho: () -> Unit, onSelect: (String) -> Unit, modifier: Modifier) {
    Row(modifier.liquidGlass(CircleShape, 0.9f, dark = true).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((k, label, icon) in tabs) {
            val src = remember { MutableInteractionSource() }
            val focused by src.collectIsFocusedAsState()
            LaunchedEffect(focused) { if (focused && k != selected) { delay(220); onSelect(k) } }
            val sel = k == selected
            val fg = if (focused) Color.Black else Color.White.copy(alpha = if (sel) 1f else 0.8f)
            Row(
                Modifier
                    .let { if (sel) it.focusRequester(requester) else it }
                    .tvFocus(focused, CircleShape, 1.04f, shadow = false)
                    .background(if (focused) Color.White else if (sel) Color.White.copy(alpha = 0.16f) else Color.Transparent, CircleShape)
                    .clickable(src, null) { onSelect(k) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(icon, fg, 18.dp)
                T(label, Type.headline.copy(fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp)), color = fg)
            }
        }
        // la personne connectée : un appui ouvre « Qui joue ? » (pas d'ouverture au simple passage)
        val src = remember { MutableInteractionSource() }
        val focused by src.collectIsFocusedAsState()
        val fg = if (focused) Color.Black else Color.White.copy(alpha = 0.8f)
        Row(
            Modifier.tvFocus(focused, CircleShape, 1.04f, shadow = false)
                .background(if (focused) Color.White else Color.Transparent, CircleShape)
                .clickable(src, null) { onWho() }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(DR.drawable.ic_group, fg, 18.dp)
            T(who, Type.headline.copy(fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp)), color = fg, maxLines = 1)
        }
    }
}

private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())
