package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.NetworkSafety
import android.content.Context
import app.tcgcollectiontracker.ImageCompat
import android.graphics.BitmapFactory
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.domain.scan.CardImageSource
import app.tcgcollectiontracker.domain.scan.ScanImage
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

/** Downloads printings' images (art and whole card) once and keeps them in the app's cache folder. */
class CachedCardImageSource(context: Context, private val http: HttpClient) : CardImageSource {
    private val dir = File(context.cacheDir, "art")

    override suspend fun load(url: String): ScanImage? = withContext(Dispatchers.IO) {
        val file = File(dir, digest(url) + ".jpg")
        if (!file.exists()) {
            if (!NetworkSafety.isAllowedImage(url)) return@withContext null
            val response = http.get(ImageCompat.decodable(url)) { header(HttpHeaders.UserAgent, "TcgCollectionTracker/${BuildConfig.VERSION_NAME} (Android)") }
            if (!response.status.isSuccess()) return@withContext null
            // Android empties cache folders when storage runs low, even while the app runs.
            dir.mkdirs()
            val tmp = File(dir, file.name + ".part")
            tmp.writeBytes(response.readRawBytes())
            tmp.renameTo(file)
        }
        BitmapFactory.decodeFile(file.path)?.let(::BitmapScanImage)
    }

    private fun digest(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
