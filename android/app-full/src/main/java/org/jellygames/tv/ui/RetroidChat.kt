package org.jellygames.tv.ui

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellygames.core.api.Log
import org.jellygames.core.stream.SessionControl
import org.jellygames.core.stream.StreamSession
import org.jellygames.tv.PlayerActivity
import java.io.File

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

/** Micro ouvert du salon, retenu par personne. */
object MicPref {
    private fun key() = "liveMic:" + (org.jellygames.core.domain.AppModel.instance.profile.value?.key ?: "")
    fun get() = org.jellygames.core.domain.AppModel.instance.prefs.getString(key()) == "1"
    fun set(on: Boolean) = org.jellygames.core.domain.AppModel.instance.prefs.putString(key(), if (on) "1" else "0")
}

/** Ouvre / coupe le micro (demande la permission si besoin, réglages Android si refusée pour de bon). */
@Composable
fun rememberMicToggle(s: StreamSession): (Boolean) -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { MicPref.set(true); s.mic.start(); s.control.show("🎙 Micro ouvert : le salon t'entend") }
        else micDenied(ctx, s.control)
    }
    return remember(s) {
        { on: Boolean ->
            if (!on) { MicPref.set(false); s.mic.stop(); s.control.show("🎙 Micro coupé") }
            else if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                MicPref.set(true); s.mic.start(); s.control.show("🎙 Micro ouvert : le salon t'entend")
            } else ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

private fun micDenied(ctx: android.content.Context, c: SessionControl) {
    val act = ctx as? android.app.Activity
    if (act != null && !act.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
        c.show("🎤 Active « Micro » dans les autorisations de l'appli")
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", ctx.packageName, null))) }
    } else c.show("🎤 Le micro sert au salon vocal et aux vocaux du chat")
}

/** En partie : le micro se rouvre tout seul si la personne l'a laissé ouvert. */
@Composable
fun RetroidMicAuto(s: StreamSession) {
    val ctx = LocalContext.current
    val connected by s.connected.collectAsState()
    LaunchedEffect(connected) {
        if (connected && MicPref.get() && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) s.mic.start()
    }
}

/**
 * Panneau de droite du menu (Retroid) : le chat de la partie, un champ de texte (clavier Android),
 * le bouton micro (maintenir pour parler, relâcher pour envoyer) et « Gérer le salon ».
 */
@Composable
fun RetroidChatPanel(a: PlayerActivity, s: StreamSession, width: Dp, modifier: Modifier) {
    val c = s.control
    val ctx = LocalContext.current
    val open by c.chatOpen.collectAsState()
    val messages by c.messages.collectAsState()
    val spectate by c.spectate.collectAsState()
    var text by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var micAsked by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(ctx.cacheDir) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); player[0]?.release() } }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) micDenied(ctx, c) else c.show("🎤 Maintiens le bouton pendant que tu parles")
    }
    val micOn by s.mic.on.collectAsState()
    val micToggle = rememberMicToggle(s)
    fun hasMic() = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun play(id: String) {
        // téléchargé d'abord (la lecture en flux HTTP d'Android coupe ces petits fichiers)
        scope.launch {
            val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val r = org.jellygames.core.api.Http.client.newCall(okhttp3.Request.Builder().url(c.voiceUrl(id)).build()).execute()
                    r.use { if (!it.isSuccessful) null else File(ctx.cacheDir, "vocal-$id").apply { writeBytes(it.body.bytes()) } }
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

    androidx.compose.foundation.layout.Box(modifier.size(width, androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - 48.dp)) {
        Column(Modifier.background(Color(0xE61C1C1E), RoundedCornerShape(17.dp)).glassLight(RoundedCornerShape(17.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("💬 Chat", Type.title3)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(if (micOn) "🎙 Micro ouvert" else "🎙 Micro coupé", { micToggle(!micOn) }, style = Type.callout,
                    padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp), glass = false)
                val n = spectate?.count ?: 0
                Pill(if (n > 0) "👥 Gérer le salon · $n" else "👥 Gérer le salon", { a.menuPage.value = "salon" },
                    style = Type.callout, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp), glass = false)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!open) item {
                    T("Le chat s'ouvre dès que quelqu'un regarde ou rejoint ta partie. Gère qui peut entrer dans le salon.",
                        Type.callout, color = Secondary)
                }
                items(messages, key = { it.id }) { m ->
                    when {
                        m.kind == "sys" -> T(m.text ?: "", Type.caption.copy(fontWeight = FontWeight.Normal), color = Tertiary)
                        m.kind == "voice" && m.voice != null -> Row(
                            Modifier.background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                .pointerInput(m.id) { detectTapGestures { play(m.voice!!) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            T(m.who ?: "?", Type.callout.copy(fontWeight = FontWeight.SemiBold))
                            T("▶ 🎤 ${m.dur?.let { String.format(java.util.Locale.FRANCE, "%.0f s", it) } ?: "vocal"}", Type.callout)
                        }
                        else -> T("${m.who ?: "?"} : ${m.text.orEmpty()}", Type.callout)
                    }
                }
            }
            // messages rapides
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SessionControl.QUICK) { q ->
                    Pill(q, { if (!closed()) c.say(q) }, style = Type.callout,
                        padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 5.dp), glass = false)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicTextField(text, { text = it },
                    Modifier.weight(1f).background(Color.White, CircleShape).padding(horizontal = 14.dp, vertical = 9.dp),
                    textStyle = Type.body.copy(color = Color.Black), singleLine = true, cursorBrush = SolidColor(Color.Black),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                    decorationBox = { inner -> Box { if (text.isEmpty()) T("Écrire dans le chat…", Type.body, color = Color.Black.copy(alpha = 0.4f)); inner() } })
                Pill("➤", { send() }, glass = false, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 9.dp))
                // maintenir pour enregistrer, relâcher pour envoyer
                Box(Modifier.size(44.dp).background(if (recording) Red else Color.White.copy(alpha = 0.18f), CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            if (!hasMic()) { if (!micAsked) { micAsked = true }; askMic.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                            if (!recorder.start(ctx)) { c.show("🎤 Micro indisponible"); return@detectTapGestures }
                            recording = true
                            val released = tryAwaitRelease()
                            recording = false
                            val clip = recorder.stop()
                            if (released && clip != null && !closed()) c.sendVoice(clip.first, clip.second)
                            else if (released) c.show("🎤 Maintiens le bouton pendant que tu parles")
                        })
                    }, contentAlignment = Alignment.Center) {
                    T("🎤", Type.title3)
                }
            }
            if (recording) T("● Enregistrement… relâche pour envoyer (15 s max)", Type.caption, color = Red)
        }
    }
}
