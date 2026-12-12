package org.jellygames.phone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellygames.core.api.Http
import org.jellygames.core.api.Log
import org.jellygames.core.domain.PadLearn
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.phone.Phone
import org.jellygames.phone.PlayerActivity
import java.io.File

/*
 * Le chat de la partie, comme dans l'appli Retroid : à droite du menu pause, avec les messages
 * vocaux (maintenir le micro), le micro ouvert du salon (retenu par personne) et « Gérer le salon ».
 */

/** Enregistre un message vocal (AAC dans MP4, jusqu'à 15 s) dans le cache de l'appli. */
private class VoiceRecorder(private val dir: File) {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    fun start(ctx: android.content.Context): Boolean = runCatching {
        val f = File(dir, "voix.m4a").also { it.delete() }
        val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(44100)
        r.setAudioEncodingBitRate(48000)
        r.setMaxDuration(15_000)
        r.setOutputFile(f.absolutePath)
        r.prepare(); r.start()
        rec = r; file = f; startedAt = System.currentTimeMillis()
        true
    }.getOrElse { Log.error("micro : ${it.message}"); false }

    /** Arrête ; renvoie (octets, durée en s), ou null si trop court ou raté. */
    fun stop(): Pair<ByteArray, Double>? {
        val r = rec ?: return null
        rec = null
        val dur = (System.currentTimeMillis() - startedAt) / 1000.0
        val ok = runCatching { r.stop(); true }.getOrDefault(false)
        r.release()
        if (!ok || dur < 0.5) return null
        return file?.readBytes()?.let { it to minOf(dur, 15.0) }
    }

    fun cancel() { runCatching { rec?.stop() }; rec?.release(); rec = null }
}

private fun hasMic(ctx: android.content.Context) =
    ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun micDenied(ctx: android.content.Context, c: SessionControl) {
    val act = ctx as? android.app.Activity
    if (act != null && !act.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
        c.show("🎤 Active « Micro » dans les autorisations de l'appli")
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", ctx.packageName, null))) }
    } else c.show("🎤 Le micro sert au salon vocal et aux vocaux du chat")
}

/** Ouvre / coupe le micro du salon (permission demandée si besoin), retenu dans le profil. */
@Composable
fun rememberMicToggle(s: StreamSession): (Boolean) -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { Phone.store.update { it.copy(liveMic = true) }; s.mic.start(); s.control.show("🎙 Micro ouvert : le salon t'entend") }
        else micDenied(ctx, s.control)
    }
    return remember(s) {
        { on: Boolean ->
            if (!on) { Phone.store.update { it.copy(liveMic = false) }; s.mic.stop(); s.control.show("🎙 Micro coupé") }
            else if (hasMic(ctx)) { Phone.store.update { it.copy(liveMic = true) }; s.mic.start(); s.control.show("🎙 Micro ouvert : le salon t'entend") }
            else ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** En partie : le micro se rouvre tout seul si la personne l'a laissé ouvert. */
@Composable
fun MicAuto(s: StreamSession) {
    val ctx = LocalContext.current
    val connected by s.connected.collectAsState()
    LaunchedEffect(connected) {
        if (connected && Phone.store.current.value.liveMic && hasMic(ctx)) s.mic.start()
    }
}

/** Panneau de chat, à droite du menu pause (verre sur la vidéo floutée). */
@Composable
fun ChatPanel(a: PlayerActivity, s: StreamSession, width: Dp, modifier: Modifier) {
    val c = s.control
    val ctx = LocalContext.current
    val open by c.chatOpen.collectAsState()
    val messages by c.messages.collectAsState()
    val spectate by c.spectate.collectAsState()
    val snap by a.snapshot
    var text by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(ctx.cacheDir) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); player[0]?.release() } }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) micDenied(ctx, c) else c.show("🎤 Maintiens le bouton pendant que tu parles")
    }
    val micOn by s.mic.on.collectAsState()
    val micToggle = rememberMicToggle(s)
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }
    val scope = rememberCoroutineScope()

    fun play(id: String) {
        // téléchargé d'abord (la lecture en flux HTTP d'Android coupe ces petits fichiers)
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    Http.client.newCall(okhttp3.Request.Builder().url(c.voiceUrl(id)).build()).execute().use {
                        if (!it.isSuccessful) null else File(ctx.cacheDir, "vocal-$id").apply { writeBytes(it.body.bytes()) }
                    }
                }.getOrNull()
            }
            if (f == null) { c.show("🎤 Message vocal expiré"); return@launch }
            player[0]?.release()
            player[0] = runCatching {
                MediaPlayer().apply { setDataSource(f.absolutePath); setOnCompletionListener { f.delete() }; prepare(); start() }
            }.onFailure { Log.error("vocal : ${it.message}") }.getOrNull()
        }
    }
    fun closed(): Boolean { if (!open) c.show("💬 Le chat s'ouvre quand quelqu'un regarde ou rejoint ta partie"); return !open }
    fun send() { if (text.isNotBlank() && !closed()) { c.say(text); text = "" } }

    SnapshotGlass(snap, RoundedCornerShape(26.dp), modifier.width(width)) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Title("💬 Chat", Modifier.weight(1f), size = 18)
                Pill(if (micOn) "🎙 Micro ouvert" else "🎙 Micro coupé", { micToggle(!micOn) }, small = true, primary = micOn)
                val n = spectate?.count ?: 0
                Pill(if (n > 0) "👥 Salon · $n" else "👥 Salon", { a.menuPage.value = "salon" }, small = true)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!open) item { Sub("Le chat s'ouvre dès que quelqu'un regarde ou rejoint ta partie. Gère qui peut entrer dans le salon.", size = 13) }
                items(messages, key = { it.id }) { m ->
                    when {
                        m.kind == "sys" -> Sub(m.text ?: "", color = Tertiary, size = 12)
                        m.kind == "voice" && m.voice != null -> Row(
                            Modifier.background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                .pointerInput(m.id) { detectTapGestures { play(m.voice!!) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(m.who ?: "?", color = Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("▶ 🎤 ${m.dur?.let { String.format(java.util.Locale.FRANCE, "%.0f s", it) } ?: "vocal"}",
                                color = Color.White, fontFamily = Inter, fontSize = 14.sp)
                        }
                        else -> Text("${m.who ?: "?"} : ${m.text.orEmpty()}", color = Color.White, fontFamily = Inter, fontSize = 14.sp)
                    }
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SessionControl.QUICK) { q -> Chip(q, false) { if (!closed()) c.say(q) } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(text, { text = it }, "Écrire dans le chat…", Modifier.weight(1f), imeAction = ImeAction.Send) { send() }
                Pill("➤", { send() }, primary = text.isNotBlank(), small = true)
                // maintenir pour enregistrer, relâcher pour envoyer
                Box(Modifier.size(46.dp).let { if (recording) it.background(Red, CircleShape) else it.liquidGlass(CircleShape) }
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            if (!hasMic(ctx)) { askMic.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                            if (!recorder.start(ctx)) { c.show("🎤 Micro indisponible"); return@detectTapGestures }
                            recording = true
                            val released = tryAwaitRelease()
                            recording = false
                            val clip = recorder.stop()
                            if (released && clip != null && !closed()) c.sendVoice(clip.first, clip.second)
                            else if (released) c.show("🎤 Maintiens le bouton pendant que tu parles")
                        })
                    }, contentAlignment = Alignment.Center) {
                    Text("🎤", fontSize = 20.sp)
                }
            }
            if (recording) Text("● Enregistrement… relâche pour envoyer (15 s max)", color = Red, fontFamily = Inter, fontSize = 12.sp)
        }
    }
}

/**
 * Assistant « Configurer mes boutons » (comme l'appli Retroid) : par-dessus l'écran, une étape par
 * bouton de la manette Bluetooth. « Passer » et « Annuler » se touchent, la manette répond.
 */
@Composable
fun PadWizard() {
    val step by PadLearn.step.collectAsState()
    val done by PadLearn.done.collectAsState()
    val name by PadLearn.padName.collectAsState()
    if (step == null && done == null) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(20.dp).width(440.dp).glassTint(RoundedCornerShape(26.dp), alpha = 0.92f).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title("Configurer mes boutons", size = 20)
            if (name.isNotEmpty()) Sub(name, size = 14)
            val i = step
            if (i != null) {
                val steps = PadLearn.STEPS
                Text("Appuie sur ${steps[i].label}", color = Color.White, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                ProgressLine((i + 1f) / steps.size, Modifier.fillMaxWidth())
                Sub("Étape ${i + 1} sur ${steps.size}. Retenu pour toi et pour ce modèle de manette.", color = Tertiary, size = 12)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Passer", { PadLearn.skip() })
                    SecondaryButton("Annuler", { PadLearn.cancel() })
                }
            } else {
                Sub(done ?: "", color = Color.White, size = 15)
                PrimaryButton("OK", { PadLearn.cancel() })
            }
        }
    }
}
