package org.jellygames.phone.ui

import android.os.Build
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.PlayerController
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.phone.PlayerActivity
import org.jellygames.phone.touch.Consoles
import org.jellygames.core.domain.R as DR

@Composable
fun PlayerUi(a: PlayerActivity) {
    val ctl = a.ctl
    val session by ctl.session.collectAsState()
    val loadingVisible by ctl.loadingVisible.collectAsState()
    val menuOpen by ctl.menuOpen.collectAsState()
    val overlay by ctl.overlay.collectAsState()
    val phase by ctl.phase.collectAsState()
    val touchWanted by a.touchWanted
    val editing by a.editing
    val padConnected by a.padConnected
    val model = ctl.model
    val spectator = session?.streamUrl?.queryParameter("spectator") == "1"
    val playing = phase == PlayerController.Phase.LAUNCH && session != null && !loadingVisible && !menuOpen && !overlay && !editing
    val touchOn = playing && touchWanted && !spectator

    CompositionLocalProvider(LocalGlass provides rememberGlass()) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ a.videoFrame }, Modifier.fillMaxSize())

        // manette tactile (une seule vue, cachée quand il le faut)
        AndroidView({ a.touch }, Modifier.fillMaxSize(), update = { v -> v.visibility = if (touchOn) View.VISIBLE else View.GONE })

        // contrôles tactiles masqués (manette branchée) : menu et « afficher » discrets dans le coin
        if (playing && !touchOn) Row(Modifier.align(Alignment.TopStart).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CornerButton("☰") { ctl.toggleMenu() }
            if (!spectator) CornerButton("🎮 Tactile") { a.showTouch() }
        }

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
            val taken by s.slotTaken.collectAsState()
            val fatal by s.fatalError.collectAsState()
            when {
                fatal != null -> Panel(a, Modifier.align(Alignment.Center).width(440.dp)) {
                    Title(fatal!!, size = 20)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Réessayer", { s.reconnect() })
                        SecondaryButton("Retour à la bibliothèque", { ctl.leave(false) })
                    }
                }
                taken && !menuOpen -> Panel(a, Modifier.align(Alignment.Center).width(460.dp)) {
                    Title("Ta partie est ouverte sur un autre écran", size = 20)
                    Sub("Elle s'affiche déjà ailleurs (un navigateur, une TV…). Ferme-la là-bas : JellyGames prend le relais tout seul dans quelques secondes.", size = 14)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Réessayer", { s.reconnect() })
                        SecondaryButton("Retour", { ctl.leave(false) })
                        SecondaryButton("Arrêter", { ctl.leave(true) }, danger = true)
                    }
                }
            }
            AnimatedVisibility(menuOpen && !editing, enter = fadeIn(tween(200)) + slideInHorizontally { -it / 6 },
                exit = fadeOut(tween(150)) + slideOutHorizontally { -it / 6 }) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = { ctl.closeMenu() }, indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() })) {
                    // comme l'appli Retroid : le menu à gauche, le chat de la partie à droite
                    GameMenu(a, s, Modifier.align(Alignment.CenterStart).padding(start = 24.dp, top = 12.dp, bottom = 12.dp))
                    val chatW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 380.dp - 72.dp
                    if (chatW >= 260.dp) ChatPanel(a, s, chatW, Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        .padding(end = 24.dp, top = 12.dp, bottom = 12.dp).clickable(enabled = false) {})
                }
            }
            MicAuto(s)
            val spectate by s.control.spectate.collectAsState()
            spectate?.admin?.let { who ->
                Text(if (spectate?.adminControl == true) "🛠 $who (administrateur) a pris la main sur ta session pour t'aider"
                     else "🛠 $who (administrateur) regarde ta session pour t'aider",
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).background(Orange, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 6.dp), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            val toast by s.control.toast.collectAsState()
            AnimatedVisibility(toast != null, Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
                enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
                var last by remember { mutableStateOf("") }
                toast?.let { last = it }
                Text(last, Modifier.glassTint(CircleShape, 0.8f, alpha = 0.88f).padding(horizontal = 15.dp, vertical = 8.dp),
                    color = Color.White, fontFamily = Inter, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (editing) {
            val profile by a.store.current.collectAsState()
            TouchEditor(
                initial = a.store.layoutFor(a.console, a.gameId),
                padType = profile.padType, haptics = profile.haptics,
                gameId = a.gameId, gameName = ctl.game?.name, startForGame = a.store.hasGameLayout(a.gameId),
                onHaptics = { v -> a.store.update { it.copy(haptics = v) } },
                onSave = { l, forGame -> a.store.saveLayout(l, if (forGame) a.gameId else null); a.reloadLayout(); a.editing.value = false },
                onResetSaved = { forGame -> a.store.resetLayout(a.console, if (forGame) a.gameId else null) },
                onClose = { a.reloadLayout(); a.editing.value = false },
                opaque = false,
            )
        }
        PadChooser(ctl, padConnected)
        PadWizard()
    }
    }
}

@Composable
private fun CornerButton(text: String, onClick: () -> Unit) {
    Text(text, Modifier.glassTint(CircleShape, 0.7f, alpha = 0.5f).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 7.dp),
        color = Color.White.copy(alpha = 0.9f), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
}

/** « Quelle manette utilises-tu ? » (seulement si une manette est branchée), puis « Appuie sur le bouton A ». */
@Composable
private fun BoxScope.PadChooser(ctl: PlayerController, padConnected: Boolean) {
    val phase by ctl.phase.collectAsState()
    val idx by ctl.padIndex.collectAsState()
    if (phase == PlayerController.Phase.LAUNCH) return
    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
        PageBackground()
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(20.dp)) {
            if (phase == PlayerController.Phase.MEASURE) {
                Title(PlayerController.MEASURE_TEXT, size = 24)
                Sub(PlayerController.MEASURE_SUB, Modifier.widthIn(max = 520.dp))
                SecondaryButton("Revenir au choix", { ctl.abandonChoice() })
            } else {
                Title("Quelle manette utilises-tu ?", size = 24)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ctl.padOptions.forEachIndexed { i, o ->
                        val sel = i == idx
                        val shape = RoundedCornerShape(20.dp)
                        Column(
                            Modifier.width(180.dp).let { if (sel) it.clip(shape).background(Color.White) else it.liquidGlass(shape) }
                                .clickable { ctl.chooseByTouch(i) }.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(o.title, color = if (sel) Color.Black else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(o.sub, color = if (sel) Color.Black.copy(alpha = 0.6f) else Secondary, fontSize = 13.sp)
                        }
                    }
                }
                Sub(if (padConnected) "Touche ta manette, ou utilise ◀ ▶ et A · Retour pour annuler" else "Touche ta manette · Retour pour annuler", color = Tertiary, size = 13)
            }
        }
    }
}

/** Boutons de l'écran de chargement : Reconnecter Steam, Réessayer (étape trop longue), Annuler (toujours visible). */
@Composable
private fun LoadingActions(ctl: PlayerController, error: Boolean, stuck: Boolean, steamAccount: String?) {
    if (error) { PrimaryButton("Retour", { ctl.leave(false) }); return }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        steamAccount?.let { acc -> PrimaryButton("🔑 Reconnecter Steam", { ctl.reconnectSteam(acc) }) }
        if (stuck) SecondaryButton("↻ Réessayer", { ctl.retry() })
        SecondaryButton("Annuler", { ctl.cancel() })
    }
}

/** Panneau en verre au-dessus de la vidéo (capture floutée de la vidéo derrière). */
@Composable
private fun Panel(a: PlayerActivity, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val snap by a.snapshot
    SnapshotGlass(snap, RoundedCornerShape(24.dp), modifier) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Écran de chargement : image du jeu floutée et assombrie, logo, roue, texte, barre de progression. */
@Composable
fun LoadingScreen(model: AppModel, game: org.jellygames.core.api.Game?, title: String, text: String, sub: String,
                  progress: Float?, error: String?, notice: String? = null, actions: (@Composable () -> Unit)? = null) {
    var logoFailed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        game?.let { g ->
            Box(Modifier.fillMaxSize().glassSource().let { if (Build.VERSION.SDK_INT >= 31) it.blur(20.dp) else it }) {
                Artwork(model.client.backdropUrl(g), Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.55f else 0.72f)))
        }
        Column(Modifier.align(Alignment.Center).padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val logo = game?.let { model.client.artUrl(it, "logo") } ?: if (game == null) model.client.logoUrl else null
            if (logo != null && !logoFailed) Artwork(logo, Modifier.heightIn(max = 90.dp).widthIn(max = 300.dp), ContentScale.Fit) { logoFailed = true }
            else Title(title, size = 26)
            if (error != null) {
                Text(error, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 480.dp))
            } else {
                Spinner(30.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    if (sub.isNotEmpty()) Text(sub, Modifier.widthIn(max = 480.dp), color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp, textAlign = TextAlign.Center)
                    progress?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ProgressLine(it / 100f, Modifier.width(240.dp))
                            Text(if (it > 0f && it < 100f) "${it.toInt()} %" else "", Modifier.width(40.dp), color = Secondary, fontSize = 12.sp)
                        }
                    }
                    notice?.let { n -> Text(n, Modifier.widthIn(max = 480.dp), color = Orange, fontSize = 14.sp, textAlign = TextAlign.Center) }
                }
            }
            actions?.invoke()
        }
    }
}

/** Menu en jeu : Pause, Manettes (et contrôles tactiles), Qualité d'image, Chat, Salon, Redémarrer, Quitter. */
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
    val touchWanted by a.touchWanted
    val padConnected by a.padConnected

    androidx.compose.runtime.LaunchedEffect(request) { if (request != null) page = "ask" else if (page == "ask") page = "main" }
    val wanted by a.menuPage
    androidx.compose.runtime.LaunchedEffect(wanted) { wanted?.let { page = it; a.menuPage.value = null } }
    val micOn by s.mic.on.collectAsState()
    val micToggle = rememberMicToggle(s)
    a.menuBack = { if (page != "main") { page = "main"; true } else false }

    val heading = when (page) {
        "pads" -> "Manettes"; "quality" -> "Qualité d'image"; "chat" -> "Chat"; "salon" -> "Salon"
        "ask" -> if (request?.wantsToPlay == true) "Joueur" else "Spectateur"
        "quit" -> if (c.isGuest) "Quitter la partie ?" else "Quitter le jeu ?"
        else -> "Pause · ${ctl.request.name}"
    }
    val snap by a.snapshot
    SnapshotGlass(snap, RoundedCornerShape(26.dp), modifier.width(380.dp).fillMaxHeight().clickable(enabled = false) {}) {
    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Title(heading, size = 20, modifier = Modifier.padding(bottom = 4.dp))
        when (page) {
            "main" -> {
                MenuRow("Reprendre", DR.drawable.ic_play_arrow, { ctl.closeMenu() })
                val padT by c.padType.collectAsState()
                val steamMenus by c.steamMenus.collectAsState()
                MenuRow("Ma manette", DR.drawable.ic_sports_esports, { ctl.cyclePadType() },
                    value = if (padT == "keyboard") "Clavier / souris · relancer" else padT?.let { SessionControl.padLabel(it) } ?: ctl.padLabel())
                if (steamMenus) {
                    MenuRow("☰ Menu Steam", DR.drawable.ic_settings, { ctl.closeMenu(); c.steamKey("menu") })
                    MenuRow("⋯ Accès rapide Steam", DR.drawable.ic_settings, { ctl.closeMenu(); c.steamKey("qam") })
                }
                MenuRow("Manettes et contrôles tactiles", DR.drawable.ic_sync, { page = "pads" })
                MenuRow("Qualité d'image", DR.drawable.ic_tv, { page = "quality" })
                if (chatOpen) MenuRow("Chat", DR.drawable.ic_forum, { page = "chat" })
                if (!c.isGuest && spectate?.available == true)
                    MenuRow("Salon", DR.drawable.ic_group, { page = "salon" }, value = spectate?.count?.takeIf { it > 0 }?.toString() ?: "")
                if (!c.isGuest) MenuRow("Redémarrer le jeu", DR.drawable.ic_refresh, { c.restartGame(); ctl.closeMenu() })
                MenuRow("Retour à la bibliothèque (la partie continue)", DR.drawable.ic_chevron_left, { ctl.leave(false) })
                MenuRow(if (c.isGuest) "Quitter la partie" else "Quitter le jeu", DR.drawable.ic_cancel, { page = "quit" }, danger = true)
            }
            "pads" -> {
                Sub("Contrôles tactiles · ${Consoles.title(a.console)}", color = Tertiary, size = 12)
                MenuRow(if (touchWanted) "Masquer les contrôles tactiles" else "Afficher les contrôles tactiles", DR.drawable.ic_visibility,
                    { if (touchWanted) a.hideTouch() else a.showTouch(); ctl.closeMenu() })
                MenuRow("Modifier la disposition", DR.drawable.ic_settings, { a.editing.value = true })
                if (padConnected) Sub("Une manette est branchée : les contrôles tactiles se masquent seuls et reviennent si elle se déconnecte.", size = 12)
                Sub("Manettes branchées au jeu", color = Tertiary, size = 12, modifier = Modifier.padding(top = 6.dp))
                val players = s.gamepads.players
                if (players.isEmpty()) Sub("Aucune manette branchée au jeu : appuie sur un bouton pour la brancher.", size = 13)
                players.forEach { (n, p) -> Text("🎮 Joueur $p : $n", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                MenuRow("Reconnecter la manette au jeu", DR.drawable.ic_sync, { s.gamepads.reconnect(); c.show("🎮 Manette reconnectée") })
                if (padConnected) MenuRow("Configurer mes boutons", DR.drawable.ic_sports_esports, { org.jellygames.core.domain.PadLearn.start(ctl.model) })
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" })
            }
            "quality" -> {
                if (quality == null) Sub("Chargement des réglages…", size = 14) else {
                    MenuRow("Résolution", DR.drawable.ic_tv, { c.cycleResolution() }, value = c.resLabel(wantedRes))
                    MenuRow("Débit", DR.drawable.ic_sensors, { c.cycleBitrate() }, value = SessionControl.brLabel(wantedBr))
                    MenuRow("Images par seconde", DR.drawable.ic_monitoring, { c.cycleFps() }, value = SessionControl.fpsLabel(wantedFps))
                    if (quality?.fixedResolution == true) Sub("La résolution et le débit Auto s'appliquent au prochain lancement du jeu.", size = 12)
                }
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" })
            }
            "chat" -> {
                Column(Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState(Int.MAX_VALUE)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    messages.takeLast(10).forEach { m ->
                        if (m.kind == "sys") Sub(m.text ?: "", size = 12)
                        else Text("${m.who ?: "?"} : ${if (m.kind == "voice") "🎤 message vocal" else m.text.orEmpty()}", color = Color.White, fontSize = 14.sp)
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(SessionControl.QUICK) { q -> Chip(q, false) { c.say(q) } }
                }
                var text by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassField(text, { text = it }, "Écrire dans le chat…", Modifier.weight(1f),
                        imeAction = androidx.compose.ui.text.input.ImeAction.Send) { c.say(text); text = "" }
                    Pill("Envoyer", { c.say(text); text = "" }, enabled = text.isNotBlank(), small = true)
                }
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" })
            }
            "salon" -> {
                val sp = spectate
                val players = sp?.players.orEmpty()
                if ((sp?.maxPlayers ?: 1) > 1) Sub("🎮 Joueur 1 : toi" + players.joinToString("") { " · Joueur ${(it.pad ?: 0) + 1} : ${it.name}" }, size = 13)
                players.forEach { p -> MenuRow("Retirer ${p.name} (joueur ${(p.pad ?: 0) + 1})", DR.drawable.ic_close, { c.kick(p.name) }, danger = true) }
                sp?.watchers.orEmpty().forEach { n -> MenuRow("Retirer $n (spectateur)", DR.drawable.ic_close, { c.kick(n) }, danger = true) }
                // refusé par erreur : on peut encore laisser entrer (10 min)
                sp?.refused.orEmpty().forEach { r ->
                    MenuRow("Autoriser ${r.name} (refusé, ${if (r.wantsToPlay) "jouer" else "regarder"})", DR.drawable.ic_check, { c.allow(r) })
                }
                // salon vocal : ton micro mélangé au son de la partie pour les autres, retenu pour la suite
                MenuRow("Laisser mon micro ouvert", DR.drawable.ic_check, { micToggle(!micOn) }, value = if (micOn) "Oui" else "Non")
                MenuRow("Qui peut rejoindre ou regarder", DR.drawable.ic_visibility, { c.cycleSpectateMode() }, value = SessionControl.modeLabel(sp?.mode))
                if ((sp?.count ?: 0) > 0) MenuRow("Tout le monde dehors", DR.drawable.ic_block, { c.stopSpectators() }, danger = true)
                MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" })
            }
            "ask" -> request?.let { r ->
                Text(if (r.wantsToPlay) "🎮 ${r.name} veut jouer avec toi (joueur ${r.pad?.toString() ?: "?"})" else "👀 ${r.name} veut regarder ta partie",
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Sub(if (r.wantsToPlay) "Il jouera avec sa manette et pourra écrire dans le chat." else "Il verra ta partie et pourra écrire dans le chat, sans rien contrôler.", size = 14)
                MenuRow("Accepter", DR.drawable.ic_check, { c.answer(true); page = "main" })
                MenuRow("Refuser", DR.drawable.ic_close, { c.answer(false); page = "main" }, danger = true)
            }
            "quit" -> {
                val idle = vmIdle
                if (idle != null && !c.isGuest) {
                    Sub("Ce jeu tourne dans la VM de jeux. Pour appliquer des réglages du jeu, redémarre-le : la VM reste allumée. " +
                        "Si tu quittes, elle reste prête $idle min pour relancer vite, puis s'éteint et rend la carte graphique au serveur.", size = 13)
                    MenuRow("Redémarrer le jeu (la VM reste allumée)", DR.drawable.ic_refresh, { c.restartGame(); ctl.closeMenu() })
                    MenuRow("Quitter, la VM reste prête", DR.drawable.ic_close, { ctl.leave(true) })
                    MenuRow("Quitter et éteindre la VM", DR.drawable.ic_power_settings_new, { ctl.leave(true, vmOff = true) }, danger = true)
                    MenuRow("Retour", DR.drawable.ic_chevron_left, { page = "main" })
                } else {
                    Sub(if (c.isGuest) "Tu quittes le salon, la partie continue pour l'hôte." else "La partie s'arrête (pense à sauvegarder dans le jeu).", size = 14)
                    MenuRow(if (c.isGuest) "Oui, quitter" else "Oui, quitter le jeu", DR.drawable.ic_cancel, { ctl.leave(true) }, danger = true)
                    MenuRow("Non, revenir", DR.drawable.ic_chevron_left, { page = "main" })
                }
            }
        }
    }
    }
}
