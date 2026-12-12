package org.jellygames.tv.ui

import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.SteamGame
import org.jellygames.core.api.SteamLibrary
import org.jellygames.core.api.readable
import org.jellygames.core.domain.AppModel
import org.jellygames.core.domain.RomImport
import org.jellygames.core.domain.R as DR

@Composable
private fun AddBackground() = Box(Modifier.fillMaxSize().glassSource().background(
    Brush.radialGradient(listOf(Color(0xFF29295A), Color(0xFF14141F), Color.Black), radius = 1400f,
        center = androidx.compose.ui.geometry.Offset(960f, 0f))))

/** Onglet « Ajouter » : jeux Steam, ROM, connexion de son compte Steam. */
@Composable
fun AddScreen(model: AppModel, onSteam: () -> Unit, onRoms: () -> Unit, top: FocusRequester) {
    val ctx = LocalContext.current
    val sa by model.steamAccounts.collectAsState()
    val catalog by model.canUseCatalog.collectAsState()
    val mine = sa?.accounts?.firstOrNull { it.mine == true }
    val openable = sa?.accounts.orEmpty().filter { it.loggedIn == true }
    var pickSteam by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        AddBackground()
        Column(Modifier.align(Alignment.Center).let { if (org.jellygames.tv.BuildConfig.HANDHELD) it else it.focusProperties { up = top } }, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(13.dp)) {
            T("Ajouter des jeux", Type.page.copy(fontSize = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp)))
            T("Chaque jeu ajouté apparaît tout de suite dans la bibliothèque, avec ses étapes.", Type.title3.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = Secondary)
            Column(Modifier.padding(top = 10.dp).width(380.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (sa?.let { it.accounts.isNotEmpty() || it.canOwn == true } == true)
                    Pill("Jeux Steam", onSteam, Modifier.fillMaxWidth(), DR.drawable.ic_sports_esports)
                if (catalog) Pill("Importer des jeux rétro (ROM)", onRoms, Modifier.fillMaxWidth(), DR.drawable.ic_download)
                // Steam en mode Big Picture, sans lancer de jeu : bibliothèque, installations, paramètres
                if (openable.isNotEmpty()) Pill("🎮 Steam", {
                    if (openable.size == 1) model.openSetup(ctx, "/Games/Steam/Accounts/${openable[0].id}/Open", "Steam") else pickSteam = true
                }, Modifier.fillMaxWidth())
                if (sa?.canOwn == true || mine != null) Pill(
                    if (mine?.loggedIn == true) "Mon compte Steam (réglages)" else "Connecter mon compte Steam",
                    { model.openSetup(ctx, "/Games/Me/Steam/Setup", "Steam") }, Modifier.fillMaxWidth(),
                    if (mine?.loggedIn == true) DR.drawable.ic_settings else DR.drawable.ic_key)
            }
        }
        if (pickSteam) Dialog(onDismissRequest = { pickSteam = false }) {
            val f = remember { FocusRequester() }
            LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() } }
            Column(Modifier.background(Color(0xF21C1C1E), RoundedCornerShape(17.dp)).padding(25.dp).width(380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("Quel Steam ouvrir ?", Type.title3)
                openable.forEachIndexed { i, a ->
                    MenuRow((if (a.server == true) "🖥 " else "👤 ") + (if (a.mine == true) "Mon Steam" else (a.name ?: "Steam")), null,
                        { pickSteam = false; model.openSetup(ctx, "/Games/Steam/Accounts/${a.id}/Open", "Steam") },
                        if (i == 0) Modifier.fillMaxWidth().focusRequester(f) else Modifier.fillMaxWidth())
                }
                MenuRow("Annuler", DR.drawable.ic_chevron_left, { pickSteam = false }, Modifier.fillMaxWidth())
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
fun SteamScreen(model: AppModel) {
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
    var tick by remember { mutableStateOf(0) }
    val acc = lib?.account
    val personal = acc != null && acc.server != true
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }

    // recharge toutes les 3 s pendant un téléchargement, sinon toutes les 15 s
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

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LazyVerticalGrid(GridCells.Adaptive(165.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    T("Jeux Steam", Type.page)
                    T("Choisis les jeux à installer : le serveur les télécharge, ils apparaissent tout de suite dans la bibliothèque et deviennent jouables à la fin.", Type.body, color = Secondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                        items(accounts, key = { it.id }) { a ->
                            Pill((if (a.server == true) "🖥  " else "👤  ") + a.title + if (a.id == accId) "  ✓" else "",
                                { accId = a.id; lib = null; picked = emptySet() },
                                if (a.id == accounts.firstOrNull()?.id) Modifier.focusRequester(first) else Modifier, style = Type.callout, glass = false)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill(if (picked.isEmpty()) "Installer" else "Installer ${picked.size} jeu${if (picked.size > 1) "x" else ""}",
                            { if (personal && share) withGuide(::install) else install() }, enabled = picked.isNotEmpty(), glass = false)
                        if (personal) Pill("Partager avec les autres : ${if (share) "Oui" else "Non"}", { share = !share }, glass = false)
                        if (acc != null) Pill("Configurer ce Steam", { openSteam() }, glass = false)
                    }
                    if (acc?.signedOut == true) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        T("⚠ Steam est déconnecté : ses jeux ne se lancent plus.", Type.body, color = Red)
                        Pill("🔑 Reconnecter Steam", { openSteam() }, glass = false)
                    }
                    acc?.busy?.let { T("🎮 $it joue avec ce compte : les jeux demandés se téléchargent à la fin de sa partie.", Type.body, color = Secondary) }
                    msg?.let { T(it, Type.body, color = Secondary) }
                    when {
                        accId == null -> T("Connecte d'abord ton compte Steam (onglet Ajouter → « Connecter mon compte Steam »).", Type.body, color = Secondary)
                        lib == null -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            TvSpinner(18.dp); T("Chargement des jeux Steam…", Type.body)
                        }
                        acc?.loggedIn == false -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            T("Ce compte Steam n'est pas encore connecté.", Type.body, color = Secondary)
                            Pill("Me connecter (QR code ou mot de passe)", { openSteam() }, glass = false)
                        }
                    }
                }
            }
            if (acc?.loggedIn != false) items(lib?.games.orEmpty(), key = { it.id }) { g -> SteamCard(g, g.id in picked, personal) { tap(g) } }
        }
        guide?.let { go ->
            Dialog(onDismissRequest = { guide = null }) {
                val f = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() } }
                Column(Modifier.background(Color(0xF21C1C1E), RoundedCornerShape(17.dp)).padding(25.dp).width(460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T("🤝 Avant de partager ton Steam", Type.title3)
                    T(GUIDE, Type.callout, color = Secondary)
                    MenuRow("C'est réglé, partager", DR.drawable.ic_check, { guide = null; go() }, Modifier.fillMaxWidth().focusRequester(f))
                    MenuRow("Ouvrir mon Steam", DR.drawable.ic_key, { guide = null; model.openSetup(ctx, "/Games/Me/Steam/Setup", "Steam") }, Modifier.fillMaxWidth())
                    MenuRow("Retour", DR.drawable.ic_chevron_left, { guide = null }, Modifier.fillMaxWidth())
                }
            }
        }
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
    Focusable(onClick) { focused ->
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(165.dp, 77.dp).tvFocus(focused, RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.08f))
                .border(2.dp, if (selected) Blue else Color.Transparent, RoundedCornerShape(7.dp))) {
                Artwork(g.header, Modifier.fillMaxSize(), widthPx = 460, heightPx = 215)
                if (g.state == "library" && !personal) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                val b = if (selected) "✓ Choisi" else if (g.state != "available") status else null
                b?.let { Badge(it, if (selected) Blue else Color.Black.copy(alpha = 0.7f), Modifier.padding(5.dp)) }
            }
            T(g.name ?: g.id, Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)),
                color = Color.White.copy(alpha = 0.85f), maxLines = 1)
            val sub = status ?: g.size?.takeIf { it > 0 }?.let { if (it >= 1_000_000_000) String.format(java.util.Locale.FRANCE, "%.1f Go", it / 1e9) else "${maxOf(1, it / 1_000_000)} Mo" } ?: ""
            T(sub, Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = Tertiary, maxLines = 1)
        }
    }
}

/** « Importer des jeux rétro (ROM) » : QR code vers le téléphone, ou clé USB / stockage de la TV. */
@Composable
fun RomScreen(model: AppModel) {
    val ctx = LocalContext.current
    val rom = remember { RomImport(model) }
    DisposableEffect(Unit) { rom.start(); onDispose { rom.dispose() } }
    val address by rom.address.collectAsState()
    val items by rom.items.collectAsState()
    val error by rom.error.collectAsState()
    val secure by rom.secure.collectAsState()
    val qr = remember(address) { address?.let { RomImport.qr(it).asImageBitmap() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) rom.upload(ctx, uris)
    }
    val hasPicker = remember {
        android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).setType("*/*").resolveActivity(ctx.packageManager) != null
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.padding(40.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.width(450.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                T("Importer des jeux rétro", Type.page)
                T("Scanne le code avec ton téléphone, puis choisis tes ROM : elles partent directement à ton serveur. JellyGames reconnaît la console, l'installe si besoin et ajoute le jeu à la bibliothèque.",
                    Type.body, color = Secondary)
                if (address != null) {
                    if (secure) T("🔒 Lien chiffré, valable 15 min, réservé à ton compte. Il s'arrête quand tu quittes cet écran.", Type.callout, color = Secondary)
                    else T("⚠ Ton serveur est en http : le lien n'est pas chiffré. Utilise son adresse https si tu en as une.", Type.callout, color = Red)
                }
                error?.let { T(it, Type.body, color = Red) }
                if (hasPicker) Pill("Choisir des fichiers (clé USB, stockage)", { picker.launch(arrayOf("*/*")) }, Modifier.focusRequester(first),
                    DR.drawable.ic_usb, glass = false)
                items.take(5).forEach { it ->
                    Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        T(it.name, Type.headline, maxLines = 1)
                        T(it.state, Type.callout, color = if (it.failed) Red else if (it.done) Green else Secondary)
                        it.progress?.let { p -> ProgressCapsule(p * 100f, Modifier.fillMaxWidth().height(3.dp)) }
                    }
                }
                T(RomImport.CONSOLES, Type.callout, color = Color.White.copy(alpha = 0.45f))
                if (!hasPicker) Pill("Actualiser la bibliothèque", { }, Modifier.focusRequester(first), glass = false)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(236.dp).background(Color.White, RoundedCornerShape(15.dp)).padding(13.dp), contentAlignment = Alignment.Center) {
                    if (qr != null) Image(qr, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.None) else TvSpinner(32.dp)
                }
                T("Garde cet écran ouvert pendant l'envoi.", Type.callout, color = Secondary)
            }
        }
    }
}
