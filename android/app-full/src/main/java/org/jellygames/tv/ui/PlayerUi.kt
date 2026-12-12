package org.jellygames.tv.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.jellygames.core.domain.AppModel
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.tv.PlayerActivity
import org.jellygames.core.domain.R as DR

@Composable
fun PlayerUi(a: PlayerActivity) {
    val ctl = a.ctl
    val session by ctl.session.collectAsState()
    val loadingVisible by ctl.loadingVisible.collectAsState()
    val menuOpen by ctl.menuOpen.collectAsState()
    val model = ctl.model

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ a.renderer }, Modifier.fillMaxSize())

        // écran de chargement : par-dessus la vidéo jusqu'à ce que le jeu soit à l'écran
        AnimatedVisibility(loadingVisible, enter = fadeIn(), exit = fadeOut(tween(500))) {
            val s = session
            val notice by ctl.notice.collectAsState()
            if (s == null) {
                val status by ctl.launchStatus.collectAsState()
                val sub by ctl.launchSub.collectAsState()
                val p by ctl.launchProgress.collectAsState()
                val err by ctl.launchError.collectAsState()
                LoadingScreen(model, ctl.game, ctl.request.name, status, sub, if (err == null) p else null, err, notice) {
                    LoadingActions(ctl, err != null, false, null)
                }
            } else {
                val connected by s.connected.collectAsState()
                val status by s.status.collectAsState()
                val load by s.control.loading.collectAsState()
                LoadingScreen(model, ctl.game, ctl.request.name, if (connected) load.text else status,
                    if (connected) load.sub else "", if (connected) load.progress else 30f, null, notice) {
                    LoadingActions(ctl, false, connected && load.stuck, if (connected) load.steamAccount else null)
                }
            }
        }

        session?.let { s ->
            if (org.jellygames.tv.BuildConfig.HANDHELD) RetroidMicAuto(s)
            val taken by s.slotTaken.collectAsState()
            val fatal by s.fatalError.collectAsState()
            when {
                fatal != null -> GlassPanel(a, Modifier.align(Alignment.Center).width(470.dp)) {
                    T(fatal!!, Type.title3)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val f = remember { FocusRequester() }
                        LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
                        Pill("Réessayer", { s.reconnect() }, Modifier.focusRequester(f), glass = false)
                        Pill("Retour à la bibliothèque", { ctl.leave(false) }, glass = false)
                    }
                }
                taken && !menuOpen -> GlassPanel(a, Modifier.align(Alignment.Center).width(470.dp)) {
                    T("Ta partie est ouverte sur un autre écran", Type.title2)
                    T("Elle s'affiche déjà ailleurs (un navigateur, une autre TV…). Ferme-la là-bas : JellyGames prend le relais tout seul dans quelques secondes.",
                        Type.callout, color = Secondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvSpinner(16.dp); T("En attente de l'autre écran…", Type.callout, color = Secondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val f = remember { FocusRequester() }
                        LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
                        Pill("Réessayer", { s.reconnect() }, Modifier.focusRequester(f), glass = false)
                        Pill("Retour", { ctl.leave(false) }, glass = false)
                        Pill("Arrêter la partie", { ctl.leave(true) }, danger = true, glass = false)
                    }
                }
            }
            AnimatedVisibility(menuOpen, enter = fadeIn(tween(200)) + slideInHorizontally { -it / 6 },
                exit = fadeOut(tween(150)) + slideOutHorizontally { -it / 6 }) {
                Box(Modifier.fillMaxSize()) {
                    if (org.jellygames.tv.BuildConfig.HANDHELD) {
                        // Retroid : le menu à gauche, le chat à droite
                        GameMenu(a, s, Modifier.align(Alignment.CenterStart).padding(start = 20.dp))
                        val w = LocalConfiguration.current.screenWidthDp.dp - 380.dp - 60.dp
                        RetroidChatPanel(a, s, w, Modifier.align(Alignment.CenterEnd).padding(end = 20.dp))
                    } else GameMenu(a, s, Modifier.align(Alignment.CenterStart).padding(start = 40.dp))
                }
            }
            val typing by ctl.typing.collectAsState()
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val touchScreen = org.jellygames.tv.BuildConfig.HANDHELD
            // écran tactile : les touchers vont au jeu, le clavier et le menu ont leurs petits boutons
            // visibles 3 s, puis de nouveau 3 s à chaque toucher de l'écran (et au retour d'un menu)
            var showButtons by remember { mutableStateOf(true) }
            val tick by a.touchTick
            LaunchedEffect(tick, menuOpen, typing, loadingVisible) { showButtons = true; delay(3000); showButtons = false }
            AnimatedVisibility(touchScreen && showButtons && !menuOpen && !typing && !loadingVisible,
                Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut(tween(400))) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FloatButton("⌨") { ctl.openKeyboard() }
                    FloatButton("☰") { ctl.toggleMenu() }
                }
            }
            if (typing) KeyboardBar(ctl, Modifier.align(Alignment.BottomCenter))
            val spectate by s.control.spectate.collectAsState()
            spectate?.admin?.let { a ->
                T(if (spectate?.adminControl == true) "🛠 $a (administrateur) a pris la main sur ta session pour t'aider"
                  else "🛠 $a (administrateur) regarde ta session pour t'aider", Type.headline,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).background(Color(0xFFFF9500), CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp), Color.Black)
            }
            val toast by s.control.toast.collectAsState()
            AnimatedVisibility(toast != null, Modifier.align(Alignment.TopCenter).padding(top = 25.dp),
                enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
                var last by remember { mutableStateOf("") }
                toast?.let { last = it }
                T(last, Type.headline, Modifier.background(Color(0xE62C2C2E), CircleShape).padding(horizontal = 15.dp, vertical = 8.dp))
            }
        }
        PadChooser(ctl)
        PadWizard()
    }
}

/** Petit bouton rond semi-transparent (écran tactile). */
@Composable
private fun FloatButton(label: String, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        T(label, Type.title3, color = Color.White.copy(alpha = 0.85f))
    }
}

/**
 * Le clavier Android pour taper dans le jeu : chaque caractère tapé part tout de suite (touches X11
 * par Selkies), un effacement envoie Retour arrière, Entrée valide. Le champ garde ce qui a été tapé
 * pour qu'on le voie.
 */
@Composable
private fun KeyboardBar(ctl: org.jellygames.core.domain.PlayerController, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    val f = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() }; kb?.show() }
    androidx.activity.compose.BackHandler { ctl.closeKeyboard() }
    fun change(new: String) {
        val common = text.commonPrefixWith(new).length
        repeat(text.length - common) { ctl.key(org.jellygames.core.stream.Keys.BACKSPACE) }
        if (new.length > common) ctl.type(new.substring(common))
        text = new
    }
    Column(modifier.fillMaxWidth().background(Color(0xF01C1C1E)).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T("⌨ Ce que tu tapes part dans le jeu. Entrée valide.", Type.callout, color = Secondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.foundation.text.BasicTextField(
                text, ::change,
                Modifier.weight(1f).background(Color.White, CircleShape).padding(horizontal = 16.dp, vertical = 10.dp).focusRequester(f),
                textStyle = Type.body.copy(color = Color.Black), singleLine = true,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.Black),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { ctl.key(org.jellygames.core.stream.Keys.RETURN); text = "" }),
            )
            Pill("↵ Entrée", { ctl.key(org.jellygames.core.stream.Keys.RETURN); text = "" }, glass = false)
            Pill("⌫", { ctl.key(org.jellygames.core.stream.Keys.BACKSPACE); if (text.isNotEmpty()) text = text.dropLast(1) }, glass = false)
            Pill("Fermer", { kb?.hide(); ctl.closeKeyboard() }, glass = false)
        }
    }
}

/** « Quelle manette utilises-tu ? » avant de jouer, puis « Appuie sur le bouton A » pour une manette Nintendo. */
@Composable
private fun BoxScope.PadChooser(ctl: org.jellygames.core.domain.PlayerController) {
    val phase by ctl.phase.collectAsState()
    val idx by ctl.padIndex.collectAsState()
    if (phase == org.jellygames.core.domain.PlayerController.Phase.LAUNCH) return
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0xFF2E333C), Color(0xFF16171A), Color(0xFF28221E)))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
            if (phase == org.jellygames.core.domain.PlayerController.Phase.MEASURE) {
                T(org.jellygames.core.domain.PlayerController.MEASURE_TEXT, Type.page)
                T(org.jellygames.core.domain.PlayerController.MEASURE_SUB, Type.body, Modifier.widthIn(max = 520.dp), Secondary)
                T("Select ou Retour pour revenir au choix", Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
            } else {
                T("Quelle manette utilises-tu ?", Type.page)
                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ctl.padOptions.forEachIndexed { i, o ->
                        val sel = i == idx
                        Column(
                            Modifier.width(200.dp).fillMaxHeight().tvFocus(sel, RoundedCornerShape(16.dp), 1.06f)
                                .let { if (sel) it.background(Color.White, RoundedCornerShape(16.dp)) else it.liquidGlass(RoundedCornerShape(16.dp), 0.8f) }
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            T(o.title, Type.title3, color = if (sel) Color.Black else Color.White)
                            T(o.sub, Type.callout, color = if (sel) Color.Black.copy(alpha = 0.6f) else Secondary)
                        }
                    }
                }
                T("◀ ▶ pour choisir · A pour valider · Retour pour annuler", Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
            }
        }
    }
}

/** Boutons de l'écran de chargement : Reconnecter Steam, Réessayer (étape trop longue), Annuler. */
@Composable
private fun LoadingActions(ctl: org.jellygames.core.domain.PlayerController, error: Boolean, stuck: Boolean, steamAccount: String?) {
    val f = remember { FocusRequester() }
    LaunchedEffect(error, stuck, steamAccount) { delay(80); runCatching { f.requestFocus() } }
    if (error) { Pill("Retour", { ctl.leave(false) }, Modifier.focusRequester(f), glass = false); return }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            steamAccount?.let { acc -> Pill("🔑 Reconnecter Steam", { ctl.reconnectSteam(acc) }, Modifier.focusRequester(f), glass = false) }
            if (stuck) Pill("↻ Réessayer", { ctl.retry() }, glass = false)
            Pill("Annuler", { ctl.cancel() }, if (steamAccount == null) Modifier.focusRequester(f) else Modifier, glass = false)
        }
        val chosen by ctl.chosen.collectAsState()
        T(if (org.jellygames.core.domain.Pads.uiType(chosen) == "playstation") "◯ ou Retour" else "B ou Retour",
            Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
    }
}

/**
 * Panneau en verre au-dessus de la vidéo : la vidéo ne peut pas être floutée en direct (SurfaceView),
 * on floute donc une image réduite prise toutes les 300 ms, calée sous le panneau.
 */
@Composable
private fun GlassPanel(a: PlayerActivity, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val snap by a.snapshot
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shape = RoundedCornerShape(17.dp)
    val conf = LocalConfiguration.current
    // jamais plus haut que l'écran : sur un petit écran (Retroid) le menu défile, la dernière ligne
    // (« Quitter le jeu ») reste atteignable
    Box(modifier.heightIn(max = conf.screenHeightDp.dp - 24.dp).onGloballyPositioned { pos = it.positionInRoot() }.clip(shape)) {
        // le fond ne compte pas dans la taille du panneau (matchParentSize)
        Box(Modifier.matchParentSize()) {
            if (snap != null) {
                Image(snap!!.asImageBitmap(), null,
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(conf.screenWidthDp.dp, conf.screenHeightDp.dp)
                        .offset { IntOffset(-pos.x.toInt(), -pos.y.toInt()) },
                    contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                Box(Modifier.matchParentSize().background(Color(0xFF1C1C1E).copy(alpha = 0.5f)))
            } else Box(Modifier.matchParentSize().background(Color(0xFF1C1C1E).copy(alpha = 0.9f)))
        }
        Column(Modifier.glassLight(shape).verticalScroll(rememberScrollState()).padding(if (org.jellygames.tv.BuildConfig.HANDHELD) 16.dp else 25.dp),
            verticalArrangement = Arrangement.spacedBy(if (org.jellygames.tv.BuildConfig.HANDHELD) 6.dp else 9.dp), content = content)
    }
}

/** Écran de chargement : image du jeu floutée et assombrie, logo, roue, texte, barre de progression. */
@Composable
fun LoadingScreen(model: AppModel, game: org.jellygames.core.api.Game?, title: String, text: String, sub: String,
                  progress: Float?, error: String?, notice: String? = null, actions: (@Composable () -> Unit)? = null) {
    var logoFailed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        game?.let { g ->
            Box(Modifier.fillMaxSize().let { if (Build.VERSION.SDK_INT >= 31) it.blur(20.dp) else it }) {
                Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize(), widthPx = 960, heightPx = 540)
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.55f else 0.7f)))
        }
        Column(Modifier.align(Alignment.Center).padding(50.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp)) {
            val logo = game?.let { model.client.artUrl(it, "logo") } ?: if (game == null) model.client.logoUrl else null
            if (logo != null && !logoFailed) Artwork(logo, Modifier.heightIn(max = if (game == null) 90.dp else 130.dp).widthIn(max = 380.dp),
                ContentScale.Fit, 1500, 520) { logoFailed = true }
            else T(title, Type.page.copy(fontSize = 32.sp), maxLines = 2)
            if (error != null) {
                T(error, Type.title3.copy(fontWeight = FontWeight.SemiBold), Modifier.widthIn(max = 500.dp))
            } else {
                TvSpinner(32.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    T(text, Type.title3.copy(fontWeight = FontWeight.SemiBold))
                    if (sub.isNotEmpty()) T(sub, Type.callout, Modifier.widthIn(max = 500.dp), Color.White.copy(alpha = 0.65f))
                    progress?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                            ProgressCapsule(it, Modifier.width(260.dp).height(4.dp))
                            T(if (it > 0f && it < 100f) "${it.toInt()} %" else "", Type.caption, Modifier.width(40.dp), Secondary)
                        }
                    }
                    notice?.let { n -> T(n, Type.callout, Modifier.widthIn(max = 500.dp), Color(0xFFFF9F0A)) }
                }
            }
            actions?.invoke()
        }
    }
}

/** Menu en jeu, calqué sur celui du plugin : Pause, Manettes, Qualité, Chat, Salon, Redémarrer, Quitter. */
@Composable
private fun GameMenu(a: PlayerActivity, s: StreamSession, modifier: Modifier) {
    val ctl = a.ctl
    val c = s.control
    var page by remember { mutableStateOf("main") }
    val request by c.request.collectAsState()
    val chatOpen by c.chatOpen.collectAsState()
    val spectate by c.spectate.collectAsState()
    val quality by c.quality.collectAsState()
    val wantedRes by c.wantedRes.collectAsState()
    val wantedFps by c.wantedFps.collectAsState()
    val wantedBr by c.wantedBitrate.collectAsState()
    val vmIdle by c.vmIdleMin.collectAsState()
    val messages by c.messages.collectAsState()
    val first = remember { FocusRequester() }

    LaunchedEffect(request) { if (request != null) page = "ask" else if (page == "ask") page = "main" }
    LaunchedEffect(page) { delay(60); runCatching { first.requestFocus() } }
    a.menuBack = { if (page != "main") { page = "main"; true } else false }
    val wanted by a.menuPage
    LaunchedEffect(wanted) { wanted?.let { page = it; a.menuPage.value = null } }

    val heading = when (page) {
        "pads" -> "Manettes"; "quality" -> "Qualité d'image"; "chat" -> "Chat"; "salon" -> "Salon"
        "ask" -> if (request?.wantsToPlay == true) "Joueur" else "Spectateur"
        "quit" -> if (c.isGuest) "Quitter la partie ?" else "Quitter le jeu ?"
        else -> "Pause · ${ctl.request.name}"
    }
    GlassPanel(a, modifier.width(380.dp)) {
        T(heading, Type.title2.copy(fontSize = 24.sp), Modifier.padding(bottom = 4.dp), maxLines = 2)
        val f = Modifier.fillMaxWidth()
        when (page) {
            "main" -> {
                MenuRow("Reprendre", DR.drawable.ic_play_arrow, { ctl.closeMenu() }, f.focusRequester(first))
                val padT by c.padType.collectAsState()
                val steamMenus by c.steamMenus.collectAsState()
                MenuRow("Ma manette", DR.drawable.ic_sports_esports, { ctl.cyclePadType() }, f,
                    if (padT == "keyboard") "Clavier / souris · relancer" else padT?.let { org.jellygames.core.stream.SessionControl.padLabel(it) } ?: ctl.padLabel())
                if (steamMenus) {
                    MenuRow("☰ Menu Steam", DR.drawable.ic_settings, { ctl.closeMenu(); c.steamKey("menu") }, f)
                    MenuRow("⋯ Accès rapide Steam", DR.drawable.ic_settings, { ctl.closeMenu(); c.steamKey("qam") }, f)
                }
                MenuRow("Manettes branchées", DR.drawable.ic_sync, { page = "pads" }, f)
                if (org.jellygames.tv.BuildConfig.HANDHELD) MenuRow("⌨ Clavier : taper du texte dans le jeu", null, { ctl.openKeyboard() }, f)
                MenuRow("Qualité d'image", DR.drawable.ic_tv, { page = "quality" }, f)
                if (chatOpen) MenuRow("Chat", DR.drawable.ic_forum, { page = "chat" }, f)
                if (!c.isGuest && spectate?.available == true)
                    MenuRow("Salon", DR.drawable.ic_group, { page = "salon" }, f, spectate?.count?.takeIf { it > 0 }?.toString() ?: "")
                if (!c.isGuest) MenuRow("Redémarrer le jeu", DR.drawable.ic_refresh, { c.restartGame(); ctl.closeMenu() }, f)
                MenuRow("Retour à la bibliothèque (la partie continue)", DR.drawable.ic_chevron_left, { ctl.leave(false) }, f)
                MenuRow(if (c.isGuest) "Quitter la partie" else "Quitter le jeu", DR.drawable.ic_cancel, { page = "quit" }, f, danger = true)
            }
            "pads" -> {
                val players = s.gamepads.players
                if (players.isEmpty()) T("Aucune manette branchée au jeu : appuie sur un bouton pour la brancher.", Type.callout, color = Secondary)
                players.forEach { (n, p) -> T("🎮 Joueur $p : $n", Type.headline) }
                if (org.jellygames.tv.BuildConfig.HANDHELD)
                    MenuRow("Configurer mes boutons", DR.drawable.ic_sports_esports, { org.jellygames.core.domain.PadLearn.start(ctl.model) }, f)
                MenuRow("Reconnecter la manette au jeu", DR.drawable.ic_sync, { s.gamepads.reconnect(); c.show("🎮 Manette reconnectée") }, f.focusRequester(first))
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" }, f)
            }
            "quality" -> {
                if (quality == null) T("Chargement des réglages…", Type.callout, color = Secondary) else {
                    MenuRow("Résolution", DR.drawable.ic_tv, { c.cycleResolution() }, f.focusRequester(first), c.resLabel(wantedRes))
                    MenuRow("Débit", DR.drawable.ic_sensors, { c.cycleBitrate() }, f, SessionControl.brLabel(wantedBr))
                    MenuRow("Images par seconde", DR.drawable.ic_monitoring, { c.cycleFps() }, f, SessionControl.fpsLabel(wantedFps))
                    if (quality?.fixedResolution == true) T("La résolution et le débit Auto s'appliquent au prochain lancement du jeu.", Type.caption.copy(fontWeight = FontWeight.Normal), color = Secondary)
                }
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" }, if (quality == null) f.focusRequester(first) else f)
            }
            "chat" -> {
                Column(Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState(Int.MAX_VALUE)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    messages.takeLast(8).forEach { m ->
                        if (m.kind == "sys") T(m.text ?: "", Type.caption.copy(fontWeight = FontWeight.Normal), color = Secondary)
                        else T("${m.who ?: "?"} : ${if (m.kind == "voice") "🎤 message vocal" else m.text.orEmpty()}", Type.callout)
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
                    items(SessionControl.QUICK) { q ->
                        Pill(q, { c.say(q) }, if (q == SessionControl.QUICK.first()) Modifier.focusRequester(first) else Modifier,
                            style = Type.callout, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 11.dp, vertical = 6.dp), glass = false)
                    }
                }
                var text by remember { mutableStateOf("") }
                TvField(text, { text = it }, "Écrire dans le chat…", f) { c.say(text); text = "" }
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" }, f)
            }
            "salon" -> {
                val sp = spectate
                val players = sp?.players.orEmpty()
                if ((sp?.maxPlayers ?: 1) > 1) T("🎮 Joueur 1 : toi" + players.joinToString("") { " · Joueur ${(it.pad ?: 0) + 1} : ${it.name}" }, Type.callout, color = Secondary)
                players.forEach { p -> MenuRow("Retirer ${p.name} (joueur ${(p.pad ?: 0) + 1})", DR.drawable.ic_close, { c.kick(p.name) }, f, danger = true) }
                sp?.watchers.orEmpty().forEach { n -> MenuRow("Retirer $n (spectateur)", DR.drawable.ic_close, { c.kick(n) }, f, danger = true) }
                // refusé par erreur : on peut encore laisser entrer (10 min)
                sp?.refused.orEmpty().forEach { r ->
                    MenuRow("Autoriser ${r.name} (refusé, ${if (r.wantsToPlay) "jouer" else "regarder"})", DR.drawable.ic_check, { c.allow(r) }, f)
                }
                MenuRow("Qui peut rejoindre ou regarder", DR.drawable.ic_visibility, { c.cycleSpectateMode() }, f.focusRequester(first), SessionControl.modeLabel(sp?.mode))
                if (org.jellygames.tv.BuildConfig.HANDHELD) {
                    // salon vocal : ton micro mélangé au son de la partie pour les autres, retenu pour la suite
                    val micOn by s.mic.on.collectAsState()
                    val micToggle = rememberMicToggle(s)
                    MenuRow("Laisser mon micro ouvert", DR.drawable.ic_check, { micToggle(!micOn) }, f, if (micOn) "Oui" else "Non")
                }
                if ((sp?.count ?: 0) > 0) MenuRow("Tout le monde dehors", DR.drawable.ic_block, { c.stopSpectators() }, f, danger = true)
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" }, f)
            }
            "ask" -> request?.let { r ->
                T(if (r.wantsToPlay) "🎮 ${r.name} veut jouer avec toi (joueur ${r.pad?.toString() ?: "?"})" else "👀 ${r.name} veut regarder ta partie", Type.title3)
                T(if (r.wantsToPlay) "Il jouera avec sa manette et pourra écrire dans le chat." else "Il verra ta partie et pourra écrire dans le chat, sans rien contrôler.",
                    Type.callout, color = Secondary)
                MenuRow("Accepter", DR.drawable.ic_check, { c.answer(true); page = "main" }, f.focusRequester(first))
                MenuRow("Refuser", DR.drawable.ic_close, { c.answer(false); page = "main" }, f, danger = true)
            }
            "quit" -> {
                val idle = vmIdle
                if (idle != null && !c.isGuest) {
                    T("Ce jeu tourne dans la VM de jeux. Pour appliquer des réglages du jeu, redémarre-le : la VM reste allumée. " +
                        "Si tu quittes, elle reste prête $idle min pour relancer vite, puis s'éteint et rend la carte graphique au serveur.", Type.callout, color = Secondary)
                    MenuRow("Redémarrer le jeu (la VM reste allumée)", DR.drawable.ic_refresh, { c.restartGame(); ctl.closeMenu() }, f)
                    MenuRow("Quitter, la VM reste prête", DR.drawable.ic_close, { ctl.leave(true) }, f)
                    MenuRow("Quitter et éteindre la VM", DR.drawable.ic_power_settings_new, { ctl.leave(true, vmOff = true) }, f, danger = true)
                    MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" }, f.focusRequester(first))
                } else {
                    T(if (c.isGuest) "Tu quittes le salon, la partie continue pour l'hôte." else "La partie s'arrête (pense à sauvegarder dans le jeu).",
                        Type.callout, color = Secondary)
                    MenuRow(if (c.isGuest) "Oui, quitter" else "Oui, quitter le jeu", DR.drawable.ic_cancel, { ctl.leave(true) }, f, danger = true)
                    MenuRow("Non, revenir", DR.drawable.ic_chevron_left, { page = "main" }, f.focusRequester(first))
                }
            }
        }
    }
}
