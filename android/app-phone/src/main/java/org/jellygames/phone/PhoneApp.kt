package org.jellygames.phone

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jellygames.core.api.Http
import org.jellygames.core.domain.AppConfig
import org.jellygames.core.domain.AppModel
import org.jellygames.core.stream.StreamSettings
import org.jellygames.phone.store.PhoneStore

class PhoneApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        val model = AppModel.init(this, AppConfig(
            version = BuildConfig.VERSION_NAME,
            streamDefaults = PHONE_DEFAULTS,
            social = true,
            homeChannel = false,
            playerActivity = PlayerActivity::class.java,
            mainActivity = MainActivity::class.java,
            channelLogo = R.mipmap.ic_launcher,
        ))
        Phone.store = PhoneStore(this)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // la personne connectée change : ses réglages de téléphone suivent
        scope.launch {
            model.profile.collect { pr ->
                if (pr != null && pr.key != Phone.store.currentKey) Phone.store.activate(pr.key, model.client, pr.userId)
            }
        }
        scope.launch {
            var known = model.profiles.value.map { it.key }.toSet()
            model.profiles.collect { list ->
                val now = list.map { it.key }.toSet()
                (known - now).forEach { Phone.store.forget(it) }      // personne retirée de ce téléphone
                known = now
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("images")).maxSizeBytes(256L * 1024 * 1024).build() }
        .build()

    companion object {
        val PHONE_DEFAULTS = StreamSettings.Companion.Defaults("1920x1080", 60, 0, false)
    }
}

/** État de l'app téléphone partagé entre les écrans. */
object Phone {
    lateinit var store: PhoneStore
    /** Qualité réduite demandée pour la prochaine partie (lancée hors Wi-Fi). */
    @Volatile var lowQualityNext = false

    /** Le téléphone n'est ni en Wi-Fi ni en Ethernet (réseau mobile, ou rien). */
    fun onMobileData(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }
}
