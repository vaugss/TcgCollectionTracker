package app.tcgcollectiontracker

import app.tcgcollectiontracker.NetworkSafety.safeTimeouts
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import app.tcgcollectiontracker.domain.sync.SyncEngine
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

@HiltAndroidApp
class TcgCollectionTrackerApp : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var sync: SyncEngine
    @Inject lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        // Only this app, unmodified, may reach the cloud (enforced in the Firebase console).
        if (BuildConfig.FIREBASE) AppCheck.install(this)
        // Syncs whenever someone is signed in; does nothing otherwise.
        sync.start(appScope)
    }

    /**
     * Scryfall's image CDN rejects OkHttp's default User-Agent with HTTP 400,
     * so card images go through a client that identifies the app.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val client = OkHttpClient.Builder()
            .safeTimeouts()
            .addInterceptor(NetworkSafety.responseSize)
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val usable = ImageCompat.decodable(url)
                chain.proceed(if (usable == url) chain.request() else chain.request().newBuilder().url(usable).build())
            }
            .addInterceptor(NetworkSafety.imageHosts)
            .addNetworkInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "TcgCollectionTracker/${BuildConfig.VERSION_NAME} (Android)")
                        .header("Accept", "image/*")
                        .build(),
                )
            }
            .build()
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { client }))
                // Mana and other card symbols come as SVG.
                add(SvgDecoder.Factory())
            }
            .build()
    }
}
