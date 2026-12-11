package app.tcgcollectiontracker

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Limits on what the app fetches. Card data arrives from the card sources, but also from backups
 * and the cloud, so an image address is fetched only from the hosts the card sources use.
 */
object NetworkSafety {
    /** Card and symbol images: exact hosts, or any host under these domains. */
    private val IMAGE_DOMAINS = setOf("scryfall.io", "scryfall.com", "tcgdex.net", "lorcast.io", "lorcast.com", "fabtcg.com")
    private val IMAGE_HOSTS = setOf(
        // Flesh and Blood card images, as the-fab-cube's card list gives them.
        "legendstory-production-s3-public.s3.amazonaws.com",
        "d2wlb52bya4y8z.cloudfront.net",
        "dhhim4ltzu1pj.cloudfront.net",
        "storage.googleapis.com",
    )

    /** Largest answer read from any server (the biggest, the Flesh and Blood card list, is a few MB). */
    const val MAX_RESPONSE_BYTES = 64L * 1024 * 1024

    fun isAllowedImage(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        if (!u.isHttps) return false
        val host = u.host.lowercase()
        return host in IMAGE_HOSTS || IMAGE_DOMAINS.any { host == it || host.endsWith(".$it") }
    }

    /** Refuses image requests to hosts that aren't the card sources'. */
    val imageHosts = Interceptor { chain ->
        val url = chain.request().url.toString()
        if (!isAllowedImage(url)) throw IOException("Image host not allowed: ${chain.request().url.host}")
        chain.proceed(chain.request())
    }

    /** Refuses answers larger than [MAX_RESPONSE_BYTES] (when the server says how large). */
    val responseSize = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val length = response.body.contentLength()
        if (length > MAX_RESPONSE_BYTES) {
            response.close()
            throw IOException("Response too large: $length bytes")
        }
        response
    }

    fun OkHttpClient.Builder.safeTimeouts(): OkHttpClient.Builder = this
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
}
