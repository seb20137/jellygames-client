package org.jellygames.tv.lite

import android.app.Application
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory
import com.bumptech.glide.load.engine.cache.LruResourceCache
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.request.RequestOptions
import org.jellygames.core.api.Http
import org.jellygames.core.domain.AppConfig
import org.jellygames.core.domain.AppModel
import org.jellygames.core.stream.StreamSettings
import java.io.InputStream

class LiteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppModel.init(this, AppConfig(
            version = BuildConfig.VERSION_NAME,
            streamDefaults = StreamSettings.LITE,
            social = false,
            homeChannel = false,          // Watch Next seulement : une ligne, peu coûteuse
            playerActivity = PlayerActivity::class.java,
            mainActivity = MainActivity::class.java,
            channelLogo = R.mipmap.ic_launcher,
        ))
        // images : RGB_565, cache mémoire 16 Mo, disque 64 Mo
        @Suppress("VisibleForTests")
        Glide.init(this, GlideBuilder()
            .setMemoryCache(LruResourceCache(16L * 1024 * 1024))
            .setDiskCache(InternalCacheDiskCacheFactory(this, 64L * 1024 * 1024))
            .setDefaultRequestOptions(RequestOptions().format(DecodeFormat.PREFER_RGB_565)))
        Glide.get(this).registry.replace(GlideUrl::class.java, InputStream::class.java, OkHttpUrlLoader.Factory(Http.client))
    }
}
