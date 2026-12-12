package org.jellygames.core.domain

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellygames.core.api.Log

/**
 * Écran d'accueil Android TV : chaîne « Derniers jeux » (partie en cours, derniers lancés, puis
 * d'autres jeux jouables) et « Continuer » (Watch Next) pour la partie en cours.
 * Liens : jellygames://game/<id> (page du jeu), jellygames://play/<id> (jouer).
 * Au mieux : certains lanceurs (Google TV) n'affichent pas les chaînes des apps.
 */
object HomeScreen {
    private const val PREFS = "homescreen"

    suspend fun update(model: AppModel) {
        if (Build.VERSION.SDK_INT < 26) return
        val ctx = model.appContext
        if (!ctx.packageManager.hasSystemFeature("android.software.leanback")) return
        val running = model.game(model.currentSession.value?.recompId)
        val list = buildList {
            running?.let { add(it) }
            model.recentGames.filter { it.id != running?.id }.forEach { add(it) }
            model.groupedGames.flatMap { it.second }.filter { g -> g.playable && none { it.id == g.id } }.forEach { add(it) }
        }.take(30)
        val client = model.client
        withContext(Dispatchers.IO) {
            runCatching {
                updateWatchNext(ctx, running?.let { g -> Triple(g.id, g.name, client.backdropUrl(g)) })
                if (model.config.homeChannel) updateChannel(ctx, model.config.channelLogo,
                    list.map { g -> Entry(g.id, g.name, client.backdropUrl(g) ?: client.posterUrl(g), g.id == running?.id) })
            }.onFailure { Log.error("Écran d'accueil : ${it.message}") }
        }
    }

    private data class Entry(val id: String, val name: String, val image: String?, val running: Boolean)

    @SuppressLint("RestrictedApi")
    private fun updateChannel(ctx: Context, logo: Int, entries: List<Entry>) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val helper = PreviewChannelHelper(ctx)
        var channelId = prefs.getLong("channel", -1)
        if (channelId < 0 || runCatching { helper.getPreviewChannel(channelId) }.getOrNull() == null) {
            val ch = PreviewChannel.Builder()
                .setDisplayName("Derniers jeux")
                .setAppLinkIntentUri(Uri.parse("jellygames://home"))
                .setLogo(BitmapFactory.decodeResource(ctx.resources, logo))
                .build()
            channelId = helper.publishDefaultChannel(ch)
            prefs.edit().putLong("channel", channelId).apply()
            Log.info("Écran d'accueil : chaîne créée ($channelId)")
        }
        val key = entries.joinToString("|") { "${it.id}:${it.image}:${it.running}" }
        if (prefs.getString("channelKey", null) == key) return
        ctx.contentResolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(channelId), null, null)
        entries.forEachIndexed { i, e ->
            val b = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(TvContractCompat.PreviewPrograms.TYPE_GAME)
                .setTitle(e.name)
                .setDescription(if (e.running) "Partie en cours" else null)
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                .setIntentUri(Uri.parse("jellygames://game/${e.id}"))
                .setInternalProviderId(e.id)
                .setWeight(1000 - i)
            e.image?.let { b.setPosterArtUri(Uri.parse(it)) }
            helper.publishPreviewProgram(b.build())
        }
        prefs.edit().putString("channelKey", key).apply()
        Log.info("Écran d'accueil : ${entries.size} jeux dans la chaîne")
    }

    @SuppressLint("RestrictedApi")
    private fun updateWatchNext(ctx: Context, running: Triple<String, String, String?>?) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prevId = prefs.getLong("watchNext", -1)
        val prevGame = prefs.getString("watchNextGame", null)
        if (running?.first == prevGame && (running == null || prevId >= 0)) return
        if (prevId >= 0) runCatching {
            ctx.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(prevId), null, null)
        }
        prefs.edit().remove("watchNext").remove("watchNextGame").apply()
        if (running == null) return
        val (id, name, image) = running
        val b = WatchNextProgram.Builder()
            .setType(TvContractCompat.WatchNextPrograms.TYPE_GAME)
            .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
            .setTitle(name)
            .setDescription("Partie en cours")
            .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            .setIntentUri(Uri.parse("jellygames://play/$id"))
            .setInternalProviderId(id)
        image?.let { b.setPosterArtUri(Uri.parse(it)) }
        val uri = ctx.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues())
        uri?.let { prefs.edit().putLong("watchNext", ContentUris.parseId(it)).putString("watchNextGame", id).apply() }
    }

    fun clear(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching {
            prefs.getLong("watchNext", -1).takeIf { it >= 0 }?.let {
                ctx.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null)
            }
            prefs.getLong("channel", -1).takeIf { it >= 0 }?.let {
                ctx.contentResolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(it), null, null)
            }
        }
        prefs.edit().remove("watchNext").remove("watchNextGame").remove("channelKey").apply()
    }
}
