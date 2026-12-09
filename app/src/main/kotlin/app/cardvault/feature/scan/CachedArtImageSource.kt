package app.cardvault.feature.scan

import android.content.Context
import android.graphics.BitmapFactory
import app.cardvault.BuildConfig
import app.cardvault.domain.scan.ArtImageSource
import app.cardvault.domain.scan.ScanImage
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Downloads printings' art images once and keeps them in the app's cache folder. */
class CachedArtImageSource(context: Context, private val http: HttpClient) : ArtImageSource {
    private val dir = File(context.cacheDir, "art").apply { mkdirs() }

    override suspend fun load(url: String): ScanImage? = withContext(Dispatchers.IO) {
        val file = File(dir, sha1(url) + ".jpg")
        if (!file.exists()) {
            val response = http.get(url) { header(HttpHeaders.UserAgent, "TcgCollectionTracker/${BuildConfig.VERSION_NAME} (Android)") }
            if (!response.status.isSuccess()) return@withContext null
            val tmp = File(dir, file.name + ".part")
            tmp.writeBytes(response.readRawBytes())
            tmp.renameTo(file)
        }
        BitmapFactory.decodeFile(file.path)?.let(::BitmapScanImage)
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
