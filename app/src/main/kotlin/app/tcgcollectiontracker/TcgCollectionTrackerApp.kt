package app.tcgcollectiontracker

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient

@HiltAndroidApp
class TcgCollectionTrackerApp : Application(), SingletonImageLoader.Factory {

    /**
     * Scryfall's image CDN rejects OkHttp's default User-Agent with HTTP 400,
     * so card images go through a client that identifies the app.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val client = OkHttpClient.Builder()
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
