package org.jellygames.phone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.SteamGame
import org.jellygames.core.api.SteamLibrary
import org.jellygames.core.api.readable
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.RomImport
import org.jellygames.phone.BAR_SPACE
import org.jellygames.core.domain.R as DR

/** En-tête d'un écran secondaire : bouton retour rond en verre, titre. */
@Composable
fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).liquidGlass(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(DR.drawable.ic_chevron_left, Color.White, 24.dp)
        }
        Text(title, color = Color.White, fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

/** Onglet « Ajouter » : jeux Steam, ROM depuis le téléphone, connexion de son compte Steam. */
@Composable
fun AddScreen(model: AppModel, onSteam: () -> Unit, onRoms: () -> Unit) {
    val ctx = LocalContext.current
    val sa by model.steamAccounts.collectAsState()
    val catalog by model.canUseCatalog.collectAsState()
    val mine = sa?.accounts?.firstOrNull { it.mine == true }
    val openable = sa?.accounts.orEmpty().filter { it.loggedIn == true }
    var pickSteam by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        PageBackground()
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title("Ajouter des jeux", Modifier.padding(top = 8.dp), size = 32)
            Sub("Chaque jeu ajouté apparaît tout de suite dans la bibliothèque, avec ses étapes.")
            Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(24.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sa?.let { it.accounts.isNotEmpty() || it.canOwn == true } == true)
                    MenuRow("Jeux Steam", DR.drawable.ic_sports_esports, onSteam, value = "Cocher, installer")
                if (catalog) MenuRow("Envoyer des ROM depuis ce téléphone", DR.drawable.ic_download, onRoms)
                if (openable.isNotEmpty()) MenuRow("Ouvrir Steam (Big Picture)", DR.drawable.ic_tv, {
                    if (openable.size == 1) model.openSetup(ctx, "/Games/Steam/Accounts/${openable[0].id}/Open", "Steam") else pickSteam = true
                })
                if (sa?.canOwn == true || mine != null) MenuRow(
                    if (mine?.loggedIn == true) "Mon compte Steam (réglages)" else "Connecter mon compte Steam (QR code ou lien)",
                    if (mine?.loggedIn == true) DR.drawable.ic_settings else DR.drawable.ic_key,
                    { model.openSetup(ctx, "/Games/Me/Steam/Setup", "Steam") })
                if (sa == null && !catalog) Sub("Rien à ajouter avec ce compte pour l'instant.", Modifier.padding(10.dp), color = Tertiary)
            }
        }
        if (pickSteam) GlassDialog("Quel Steam ouvrir ?", { pickSteam = false }, actions = {
            SecondaryButton("Annuler", { pickSteam = false }, Modifier.fillMaxWidth())
        }) {
            openable.forEach { a ->
                MenuRow((if (a.server == true) "🖥 " else "👤 ") + a.title, null,
                    { pickSteam = false; model.openSetup(ctx, "/Games/Steam/Accounts/${a.id}/Open", "Steam") })
            }
        }
    }
}

private const val GUIDE = """Les autres joueurs lancent tes jeux sur le serveur avec ton compte, sans jamais voir ton mot de passe.

Réglages recommandés, une fois, dans ton Steam du serveur :
1. Désactive Steam Cloud (Paramètres → Cloud) : sinon les sauvegardes des autres se mélangent aux tiennes.
2. Proton pour tous les jeux (Paramètres → Compatibilité → Activer Steam Play pour tous les autres titres).
3. À savoir : une partie à la fois par compte. Si tu joues ailleurs pendant qu'on joue à un de tes jeux, Steam coupe une des deux."""

/** Les jeux d'un compte Steam : on coche, puis « Installer N jeux ». */
@Composable
fun SteamScreen(model: AppModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sa by model.steamAccounts.collectAsState()
    val accounts = sa?.accounts.orEmpty()
    var accId by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var lib by remember { mutableStateOf<SteamLibrary?>(null) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var share by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var guide by remember { mutableStateOf<(() -> Unit)?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val acc = lib?.account
    val personal = acc != null && acc.server != true

    LaunchedEffect(accId, tick) {
        val id = accId ?: return@LaunchedEffect
        while (true) {
            try { lib = model.client.steamGames(id) } catch (e: Exception) { msg = "✖ ${e.readable()}" }
            val pending = lib?.games?.any { it.state == "queued" || it.state == "downloading" } == true
            delay(if (pending) 3000 else 15000)
        }
    }
    fun withGuide(go: () -> Unit) { if (personal && acc?.shareGuideSeen != true) guide = go else go() }
    fun install() {
        val a = accId ?: return
        val ids = picked.toList()
        scope.launch {
            try {
                model.client.steamInstall(a, ids, if (personal) share else true)
                picked = emptySet(); msg = "✔ C'est parti : les jeux sont dans la bibliothèque avec leur avancement."
                tick++; model.refresh()
            } catch (e: Exception) { msg = "✖ ${e.readable()}" }
        }
    }
    fun openSteam() = acc?.let { a ->
        model.openSetup(ctx, if (a.mine == true) "/Games/Me/Steam/Setup" else "/Games/Admin/Recomps/${a.id}/Setup", "Steam")
    }
    fun tap(g: SteamGame) {
        when (g.state) {
            "available", "installed" -> picked = if (g.id in picked) picked - g.id else picked + g.id
            "library" -> {
                val gid = g.gameId ?: return; val a = accId ?: return
                if (!personal) return
                val on = g.shared != true
                val go = { scope.launch { runCatching { model.client.steamShare(a, gid, on) }; tick++; model.refresh() }; Unit }
                if (on) withGuide(go) else go()
            }
            "queued" -> { val a = accId ?: return; scope.launch { runCatching { model.client.steamCancel(a, g.id) }; tick++ } }
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageBackground(Color(0xFF1B2838))
        Column(Modifier.fillMaxSize()) {
            TopBar("Jeux Steam", onBack)
            LazyVerticalGrid(GridCells.Adaptive(if (isWide()) 200.dp else 150.dp), Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Sub("Coche les jeux à installer : le serveur les télécharge, ils apparaissent tout de suite dans la bibliothèque et deviennent jouables à la fin.", size = 14)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(accounts, key = { it.id }) { a ->
                                Chip((if (a.server == true) "🖥 " else "👤 ") + a.title, a.id == accId) { accId = a.id; lib = null; picked = emptySet() }
                            }
                        }
                        if (personal || acc != null) Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(20.dp)).padding(vertical = 4.dp)) {
                            if (personal) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Partager les nouveaux jeux avec les autres", Modifier.weight(1f), color = Color.White, fontFamily = Inter, fontSize = 14.sp)
                                Switch(share, { share = it }, colors = glassSwitchColors())
                            }
                            if (acc != null) MenuRow("Configurer ce Steam", DR.drawable.ic_settings, { openSteam() },
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        if (acc?.signedOut == true) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("⚠ Steam est déconnecté : ses jeux ne se lancent plus.", Modifier.weight(1f), color = Red, fontFamily = Inter, fontSize = 14.sp)
                            Pill("🔑 Reconnecter", { openSteam() }, small = true)
                        }
                        acc?.busy?.let { Sub("🎮 $it joue avec ce compte : les jeux demandés se téléchargent à la fin de sa partie.", size = 14) }
                        msg?.let { Sub(it, size = 14) }
                        when {
                            accId == null -> Sub("Connecte d'abord ton compte Steam (onglet Ajouter → « Connecter mon compte Steam »).", size = 14)
                            lib == null -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Spinner(18.dp); Sub("Chargement des jeux Steam…")
                            }
                            acc?.loggedIn == false -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Sub("Ce compte Steam n'est pas encore connecté.", size = 14)
                                PrimaryButton("Me connecter (QR code ou mot de passe)", { openSteam() })
                            }
                        }
                    }
                }
                if (acc?.loggedIn != false) items(lib?.games.orEmpty(), key = { it.id }) { g -> SteamCard(g, g.id in picked, personal) { tap(g) } }
            }
        }
        if (picked.isNotEmpty()) PrimaryButton("Installer ${picked.size} jeu${if (picked.size > 1) "x" else ""}",
            { if (personal && share) withGuide(::install) else install() },
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(), DR.drawable.ic_download)
    }
    guide?.let { go ->
        GlassDialog("🤝 Avant de partager ton Steam", { guide = null }, actions = {
            PrimaryButton("C'est réglé, partager", { guide = null; go() }, Modifier.fillMaxWidth())
            SecondaryButton("Ouvrir mon Steam", { guide = null; model.openSetup(ctx, "/Games/Me/Steam/Setup", "Steam") }, Modifier.fillMaxWidth())
            SecondaryButton("Retour", { guide = null }, Modifier.fillMaxWidth())
        }) { Sub(GUIDE, size = 13) }
    }
}

@Composable
private fun SteamCard(g: SteamGame, selected: Boolean, personal: Boolean, onClick: () -> Unit) {
    val status = when (g.state) {
        "library" -> if (personal) (if (g.shared == true) "✔ Partagé" else "🔒 Pour moi") else "✔ Dans la bibliothèque"
        "installed" -> "Installé"
        "queued", "downloading" -> g.install?.text ?: "⬇ ${g.progress ?: 0} %"
        else -> null
    }
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.pressable(src, 0.95f).clickable(src, null, onClick = onClick), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(460f / 215f).clip(shape).background(Color.White.copy(alpha = 0.07f)).glassLight(shape, 0.5f)
            .border(2.5.dp, if (selected) Color.White else Color.Transparent, shape)) {
            Artwork(g.header, Modifier.fillMaxSize())
            if (g.state == "library" && !personal) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            val b = if (selected) "✓ Choisi" else if (g.state != "available") status else null
            b?.let { Badge(it, if (selected) Color.White else Color.Black.copy(alpha = 0.7f), Modifier.padding(6.dp)) }
        }
        Text(g.name ?: g.id, color = Color.White.copy(alpha = 0.9f), fontFamily = Inter, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        val sub = status ?: g.size?.takeIf { it > 0 }?.let { if (it >= 1_000_000_000) String.format(java.util.Locale.FRANCE, "%.1f Go", it / 1e9) else "${maxOf(1, it / 1_000_000)} Mo" } ?: ""
        Text(sub, color = Tertiary, fontFamily = Inter, fontSize = 12.sp, maxLines = 1)
    }
}

/**
 * Envoyer des ROM depuis le téléphone : sélecteur de fichiers Android, envoi direct au serveur par
 * morceaux avec reprise et barre de progression (pas de QR code : on est déjà sur le téléphone).
 */
@Composable
fun RomScreen(model: AppModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val rom = remember { RomImport(model) }
    DisposableEffect(Unit) { onDispose { rom.dispose() } }
    val items by rom.items.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) rom.upload(ctx, uris)
    }
    val sending = items.any { !it.done && !it.failed }
    Box(Modifier.fillMaxSize()) {
        PageBackground(Color(0xFF1E3A2A))
        Column(Modifier.fillMaxSize()) {
            TopBar("Envoyer des ROM", onBack)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = BAR_SPACE),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Sub("Choisis les fichiers de tes jeux : ils partent directement à ton serveur. JellyGames reconnaît la console, l'installe si besoin et ajoute le jeu à la bibliothèque.", size = 14)
                        PrimaryButton("Choisir des fichiers", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), DR.drawable.ic_download)
                        if (sending) Sub("Garde l'app ouverte pendant l'envoi.", color = Orange, size = 13)
                        Sub(RomImport.CONSOLES, color = Tertiary, size = 13)
                    }
                }
                items(items, key = { it.id }) { it ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(it.name, color = Color.White, fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(it.state, color = if (it.failed) Red else if (it.done) Green else Secondary, fontFamily = Inter, fontSize = 13.sp)
                        it.progress?.let { p ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ProgressLine(p, Modifier.weight(1f))
                                Text("${(p * 100).toInt()} %", color = Secondary, fontFamily = Inter, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
