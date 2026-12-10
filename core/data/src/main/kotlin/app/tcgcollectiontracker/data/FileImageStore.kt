package app.tcgcollectiontracker.data

import android.content.Context
import app.tcgcollectiontracker.domain.storage.ImageStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps scans in app-private storage under files/scans. Paths are stored relative to files/. */
class FileImageStore(context: Context) : ImageStore {
    private val root: File = context.filesDir
    private val scans = File(root, DIR)

    override suspend fun save(bytes: ByteArray, extension: String): String = withContext(Dispatchers.IO) {
        scans.mkdirs()
        val name = "${UUID.randomUUID()}.$extension"
        File(scans, name).writeBytes(bytes)
        "$DIR/$name"
    }

    override suspend fun read(path: String): ByteArray? = withContext(Dispatchers.IO) {
        resolve(path).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun delete(path: String) {
        withContext(Dispatchers.IO) { resolve(path).delete() }
    }

    override fun absolutePath(path: String): String = resolve(path).absolutePath

    private fun resolve(path: String): File {
        val file = File(root, path).canonicalFile
        require(file.path.startsWith(scans.canonicalPath)) { "Path escapes the image store: $path" }
        return file
    }

    companion object { const val DIR = "scans" }
}
