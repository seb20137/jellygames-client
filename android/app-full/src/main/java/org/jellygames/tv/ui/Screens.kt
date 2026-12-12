package org.jellygames.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.ApiException
import org.jellygames.core.api.Game
import org.jellygames.core.api.LiveGame
import org.jellygames.core.api.readable
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.DiscoveredServer
import org.jellygames.core.domain.discoverServers
import org.jellygames.core.domain.R as DR

// ------------------------------------------------------------------------------------ connexion

/**
 * Champ de saisie pour la télécommande : se déplacer dessus ne fait rien, OK ouvre le clavier.
 */
@Composable
fun TvField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
            password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, onDone: () -> Unit = {}) {
    var editing by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val edit = remember { FocusRequester() }
    val outer = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val shape = CircleShape
    val active = focused || editing
    Box(
        modifier
            .focusRequester(outer)
            .background(if (active) Color.White.copy(alpha = 0.93f) else Color.Black.copy(alpha = 0.35f), shape)
            .clickable(src, null) { editing = true }
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        val style = Type.body.copy(fontSize = 16.sp, color = if (active) Color.Black else Color.White)
        if (editing) {
            var gotFocus by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler { editing = false; kb?.hide(); outer.requestFocus() }
            val ctx = LocalContext.current
            LaunchedEffect(Unit) {
                delay(30); runCatching { edit.requestFocus() }
                // un vrai clavier est branché : pas de clavier à l'écran
                val c = ctx.resources.configuration
                val physical = c.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY &&
                    c.hardKeyboardHidden != android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES
                if (physical) kb?.hide() else kb?.show()
            }
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth().focusRequester(edit)
                    .onFocusChanged { if (it.isFocused) gotFocus = true else if (gotFocus && editing) editing = false }
                    .onPreviewKeyEvent { e ->
                        val down = e.key == Key.DirectionDown; val up = e.key == Key.DirectionUp
                        if (e.type == KeyEventType.KeyUp && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                            editing = false; kb?.hide(); outer.requestFocus(); focusManager.moveFocus(FocusDirection.Down); onDone(); true
                        } else if (e.key == Key.Enter || e.key == Key.NumPadEnter) true
                        else if (e.type == KeyEventType.KeyDown && (down || up)) {
                            editing = false; kb?.hide(); outer.requestFocus()
                            focusManager.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)
                            true
                        } else false
                    },
                textStyle = style, singleLine = true, cursorBrush = SolidColor(Color.Black),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                // Entrée : champ suivant (ou l'action du champ, ex. se connecter)
                keyboardActions = KeyboardActions(onDone = { editing = false; kb?.hide(); outer.requestFocus(); focusManager.moveFocus(FocusDirection.Down); onDone() }),
            )
        } else {
            val shown = if (password) "•".repeat(value.length) else value
            T(shown.ifEmpty { hint }, style, color = if (value.isEmpty()) (if (active) Color.Black.copy(alpha = 0.45f) else Tertiary) else style.color, maxLines = 1)
        }
    }
}

@Composable
fun LoginScreen(model: AppModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(model.prefs.server) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var message by remember { mutableStateOf(model.error.value) }
    var busy by remember { mutableStateOf(false) }
    var quickCode by remember { mutableStateOf<String?>(null) }
    var quickJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var found by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
    val first = remember { FocusRequester() }
    val loginBtn = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { if (server.isEmpty()) first.requestFocus() else loginBtn.requestFocus() }
        found = discoverServers(ctx)
    }

    fun apply(): Boolean {
        model.setServer(server)?.let { message = it; return false }
        return true
    }
    fun login() {
        if (busy || user.isEmpty() || !apply()) return
        busy = true; message = null
        scope.launch {
            try { model.finishLogin(model.client.login(user, pass)) }
            catch (e: Exception) { message = if ((e as? ApiException)?.status == 401) "Identifiants incorrects." else e.readable() }
            finally { busy = false }
        }
    }
    fun quick() {
        if (!apply()) return
        message = null
        quickJob?.cancel()
        quickJob = scope.launch {
            try {
                val st = model.client.quickConnectInitiate()
                quickCode = st.code
                while (true) {
                    delay(3000)
                    if (model.client.quickConnectState(st.secret).authenticated == true) {
                        model.finishLogin(model.client.quickConnectAuthenticate(st.secret)); return@launch
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                quickCode = null
                message = if ((e as? ApiException)?.status == 401) "La connexion rapide est désactivée sur ce serveur." else e.readable()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2E333C), Color(0xFF1E1F22), Color(0xFF28221E))))) {
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(470.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                T("JellyGames", Type.page.copy(fontSize = 38.sp))
                T("Connecte-toi à ton serveur Jellyfin.", Type.title3.copy(fontWeight = FontWeight.Normal), color = Secondary)
                if (found.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    found.take(3).forEach { s -> Pill("📡 ${s.name ?: s.address}", { server = s.address }, style = Type.callout, glass = false) }
                }
                TvField(server, { server = it }, "Serveur (ex. http://192.168.1.10:8096 ou https://jellyfin.exemple.fr)",
                    Modifier.fillMaxWidth().focusRequester(first), keyboard = KeyboardType.Uri)
                TvField(user, { user = it }, "Nom d'utilisateur", Modifier.fillMaxWidth())
                TvField(pass, { pass = it }, "Mot de passe", Modifier.fillMaxWidth(), password = true) { login() }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Pill(if (busy) "Connexion…" else "Se connecter", ::login, Modifier.focusRequester(loginBtn), enabled = user.isNotEmpty(), glass = false)
                    Pill("Connexion rapide", ::quick, glass = false)
                }
                message?.let { T(it, Type.headline, color = Red) }
            }
            quickCode?.let { code ->
                Column(
                    Modifier.liquidGlass(RoundedCornerShape(16.dp)).padding(25.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    T("Connexion rapide", Type.title2)
                    T(code, Type.page.copy(fontSize = if (org.jellygames.tv.BuildConfig.HANDHELD) 38.sp else 54.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp, fontFamily = FontFamily.Monospace), maxLines = 1)
                    T("Dans Jellyfin sur ton téléphone : Profil › Connexion rapide, puis saisis ce code.", Type.body,
                        Modifier.widthIn(max = 300.dp), Secondary)
                    val cancel = remember { FocusRequester() }
                    LaunchedEffect(code) { delay(100); runCatching { cancel.requestFocus() } }
                    Pill("Annuler", { quickJob?.cancel(); quickCode = null }, Modifier.focusRequester(cancel), glass = false)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ page d'un jeu

/** Page d'un jeu : grand fond, logo, infos, description, Jouer / Reprendre / Indisponible / Arrêter. */
@Composable
fun DetailScreen(model: AppModel, gameId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val games by model.games.collectAsState()
    val session by model.currentSession.collectAsState()
    val g = games.firstOrNull { it.id == gameId } ?: return
    val running = session?.recompId == g.id
    var stopping by remember { mutableStateOf(false) }
    var logoFailed by remember { mutableStateOf(false) }
    val primary = remember { FocusRequester() }
    LaunchedEffect(gameId) { model.client.prepare(g) }      // le serveur prépare à l'avance (VM, cache)
    LaunchedEffect(gameId, running) { delay(100); runCatching { primary.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().glassSource()) {
            Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize(), widthPx = 1920, heightPx = 1080)
            Box(Modifier.matchParentSize().background(Brush.linearGradient(
                0f to Color.Black.copy(alpha = 0.95f), 0.5f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent,
                start = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY),
                end = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f))))
        }
        // top: below the tab bar; the description gives way first so the buttons always fit
        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 40.dp, top = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val logo = model.client.artUrl(g, "logo")
            if (logo != null && !logoFailed) Artwork(logo, Modifier.heightIn(max = 130.dp).widthIn(max = 350.dp), ContentScale.Fit, 1400, 520,
                Alignment.BottomStart) { logoFailed = true }
            else T(g.name, Type.page.copy(fontSize = 35.sp), maxLines = 2)
            T(g.infoLine, Type.headline.copy(fontWeight = FontWeight.Medium), color = Secondary, maxLines = 2, modifier = Modifier.widthIn(max = 640.dp))
            g.description?.takeIf { it.isNotEmpty() }?.let { T(it, Type.body, Modifier.widthIn(max = 550.dp).weight(1f, fill = false), Color.White.copy(alpha = 0.9f), 5) }
            g.origin?.let { T(it, Type.callout, color = Color.White.copy(alpha = 0.55f)) }
            Row(horizontalArrangement = Arrangement.spacedBy(15.dp), modifier = Modifier.padding(top = 4.dp)) {
                val i = g.install
                when {
                    running -> Pill("Reprendre", { model.resumeCurrent(ctx) }, Modifier.focusRequester(primary), DR.drawable.ic_play_arrow, style = Type.title3, padding = big)
                    i != null -> Pill(i.text, {}, Modifier.focusRequester(primary), DR.drawable.ic_download, enabled = false, style = Type.title3, padding = big)
                    !g.isReady -> Pill("Pas encore prêt", {}, Modifier.focusRequester(primary), DR.drawable.ic_hourglass_top, enabled = false, style = Type.title3, padding = big)
                    g.unavailable != null -> Pill("Indisponible", {}, Modifier.focusRequester(primary), DR.drawable.ic_block, enabled = false, style = Type.title3, padding = big)
                    else -> Pill("Jouer", { model.play(ctx, g) }, Modifier.focusRequester(primary), DR.drawable.ic_play_arrow, style = Type.title3, padding = big)
                }
                if (running) Pill(if (stopping) "Arrêt…" else "Arrêter la partie", {
                    if (!stopping) { stopping = true; scope.launch { model.stopSession(); stopping = false } }
                }, icon = DR.drawable.ic_stop, danger = true, style = Type.title3, padding = big)
            }
            val reason = when {
                running -> null
                g.unavailable != null -> g.unavailable
                !g.isReady && g.install == null -> "Un administrateur doit encore le configurer."
                else -> null
            }
            reason?.let { T(it, Type.callout, color = Color.White.copy(alpha = 0.7f)) }
        }
    }
}

private val big = androidx.compose.foundation.layout.PaddingValues(horizontal = 26.dp, vertical = 11.dp)

// ------------------------------------------------------------------------------------ En direct

@Composable
fun LiveScreen(model: AppModel, onOpen: (LiveGame) -> Unit, top: FocusRequester) {
    val live by model.live.collectAsState()
    var hero by remember { mutableStateOf<LiveGame?>(null) }
    LaunchedEffect(Unit) { model.refreshLive() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().glassSource()) {
            hero?.let { l -> model.game(l.recompId)?.let { Artwork(model.client.backdropUrl(it), Modifier.fillMaxSize(), widthPx = 1920, heightPx = 1080) } }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.4f), Color.Black.copy(alpha = 0.9f)))))
        }
        Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 64.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            T("En direct", Type.page)
            if (live.isEmpty()) {
                Column(Modifier.liquidGlass(RoundedCornerShape(15.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    T("Personne ne joue en ce moment.", Type.title3)
                    T("Les parties de tes amis apparaissent ici : tu pourras les rejoindre avec ta manette ou les regarder.", Type.body, color = Secondary)
                }
            } else {
                LazyVerticalGrid(GridCells.Adaptive(230.dp), horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                    modifier = Modifier.let { if (org.jellygames.tv.BuildConfig.HANDHELD) it else it.focusProperties { up = top } }) {
                    items(live, key = { it.id }) { l ->
                        Poster(livePoster(model, l, l.subtitle) { onOpen(l) }) { hero = l }
                    }
                }
            }
        }
    }
}

/** « Rejoindre comme joueur N » / « Regarder seulement ». */
@Composable
fun LiveChoice(l: LiveGame, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
        Column(Modifier.background(Color(0xF21C1C1E), RoundedCornerShape(17.dp)).border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(17.dp))
            .padding(25.dp).width(380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("${l.userName ?: "?"} joue à ${l.recompName ?: "un jeu"}", Type.title3)
            if (l.players != null && l.maxPlayers != null && l.maxPlayers!! > 1) T("${l.players}/${l.maxPlayers} joueurs dans le salon", Type.body, color = Secondary)
            l.freePad?.let { pad -> MenuRow("🎮 Rejoindre comme joueur ${pad + 1}", null, { onPick("play") }, Modifier.fillMaxWidth().focusRequester(first)) }
            MenuRow("👀 Regarder seulement", null, { onPick("watch") }, Modifier.fillMaxWidth().let { if (l.freePad == null) it.focusRequester(first) else it })
            MenuRow("Annuler", DR.drawable.ic_chevron_left, onDismiss, Modifier.fillMaxWidth())
        }
    }
}

// ------------------------------------------------------------------------------------ « Qui joue ? »

private val AVATAR_COLORS = listOf(Color(0xFF5E5CE6), Color(0xFF0A84FF), Color(0xFF30B0C7), Color(0xFF34C759),
    Color(0xFFFF9F0A), Color(0xFFFF375F), Color(0xFFBF5AF2))

private fun avatarColor(name: String) = AVATAR_COLORS[(name.hashCode() and 0x7fffffff) % AVATAR_COLORS.size]

/**
 * Les personnes qui se sont connectées sur cette TV (chacune garde son compte, son serveur et ses
 * manettes), et un bouton pour connecter une autre personne. Appui long : la retirer de cette TV.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProfilesScreen(model: AppModel) {
    val profiles by model.profiles.collectAsState()
    var removing by remember { mutableStateOf<org.jellygames.core.api.Profile?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(profiles.size) { delay(120); runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2E333C), Color(0xFF1E1F22), Color(0xFF28221E))))) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            T("Qui joue ?", Type.page.copy(fontSize = 38.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.Top) {
                profiles.forEachIndexed { i, p ->
                    PersonTile(
                        name = p.userName, sub = p.host, color = avatarColor(p.userName), image = model.avatarUrl(p),
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        onClick = { model.selectProfile(p) }, onLongClick = { removing = p },
                    )
                }
                PersonTile(name = "Ajouter une personne", sub = "Connexion rapide ou mot de passe", color = Color.White.copy(alpha = 0.12f),
                    image = null, plus = true, modifier = if (profiles.isEmpty()) Modifier.focusRequester(first) else Modifier,
                    onClick = { model.addPerson() }, onLongClick = {})
            }
            T("Appui long sur une personne pour la retirer de cette TV.", Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
        }
        removing?.let { p ->
            Dialog(onDismissRequest = { removing = null }) {
                val f = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() } }
                Column(Modifier.background(Color(0xF21C1C1E), RoundedCornerShape(17.dp)).padding(25.dp).width(400.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T("Retirer ${p.userName} de cette TV ?", Type.title3)
                    T("Son compte n'est pas supprimé : il faudra seulement se reconnecter. Ses réglages de manette sur cette TV sont oubliés.",
                        Type.callout, color = Secondary)
                    MenuRow("Non, garder ${p.userName}", DR.drawable.ic_chevron_left, { removing = null }, Modifier.fillMaxWidth().focusRequester(f))
                    MenuRow("Retirer", DR.drawable.ic_close, { removing = null; model.removeProfile(p) }, Modifier.fillMaxWidth(), danger = true)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PersonTile(name: String, sub: String, color: Color, image: String?, modifier: Modifier = Modifier,
                       plus: Boolean = false, onClick: () -> Unit, onLongClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    var imageFailed by remember(image) { mutableStateOf(false) }
    Column(
        modifier.width(150.dp).combinedClickable(src, null, onLongClick = onLongClick, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(118.dp).tvFocus(focused, CircleShape, 1.1f).background(color, CircleShape)
            .border(if (focused) 3.dp else 0.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
            if (plus) T("+", Type.page.copy(fontSize = 50.sp, fontWeight = FontWeight.Light))
            else {
                T(name.take(1).uppercase(), Type.page.copy(fontSize = 46.sp))
                if (image != null && !imageFailed) Artwork(image, Modifier.fillMaxSize().clip(CircleShape), widthPx = 240, heightPx = 240) { imageFailed = true }
            }
        }
        T(name, Type.headline.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), if (focused) Color.White else Secondary, 2)
        T(sub, Type.caption.copy(fontWeight = FontWeight.Normal, textAlign = TextAlign.Center), Modifier.fillMaxWidth(), Tertiary, 1)
    }
}
