package app.tcgcollectiontracker.domain.storage

/** Stores scan images on the device. Paths are relative so backups restore on another phone. */
interface ImageStore {
    suspend fun save(bytes: ByteArray, extension: String = "webp"): String
    suspend fun read(path: String): ByteArray?
    suspend fun delete(path: String)
    /** Absolute location for image loaders. */
    fun absolutePath(path: String): String
}
