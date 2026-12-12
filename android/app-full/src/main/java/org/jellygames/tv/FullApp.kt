package org.jellygames.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import org.jellygames.core.api.Http
import org.jellygames.core.domain.AppConfig
import org.jellygames.core.domain.AppModel
import org.jellygames.core.stream.StreamSettings

class FullApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        AppModel.init(this, AppConfig(
            version = BuildConfig.VERSION_NAME,
            streamDefaults = StreamSettings.FULL,
            social = true,
            homeChannel = true,
            playerActivity = PlayerActivity::class.java,
            mainActivity = MainActivity::class.java,
            channelLogo = R.mipmap.ic_launcher,
            skipKnownPad = BuildConfig.HANDHELD,
        ))
        // Retroid : LED des sticks rendues à l'utilisateur quand plus aucun écran de l'appli n'est visible
        if (BuildConfig.HANDHELD) registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            var started = 0
            override fun onActivityStarted(a: android.app.Activity) { started++ }
            override fun onActivityStopped(a: android.app.Activity) {
                started--
                android.os.Handler(mainLooper).postDelayed({ if (started == 0) StickLeds.restore() }, 600)
            }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }

    /** Images : réduites à la taille d'affichage, cache mémoire + disque (le carrousel reste fluide). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("images")).maxSizeBytes(256L * 1024 * 1024).build() }
        .build()
}
