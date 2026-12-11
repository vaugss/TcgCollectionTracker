package app.tcgcollectiontracker.domain.backup

import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.limits.StoredData
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.domain.limits.EntryLimits
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.export.CollectionJson
import app.tcgcollectiontracker.domain.export.CollectionsJson
import app.tcgcollectiontracker.domain.export.CollectionsJson.toCollection
import app.tcgcollectiontracker.domain.export.CollectionsJson.toOwned
import app.tcgcollectiontracker.domain.export.CollectionsJson.toQuote
import app.tcgcollectiontracker.domain.export.EntryJson
import app.tcgcollectiontracker.domain.pricing.PricePreferences
import app.tcgcollectiontracker.domain.storage.ImageStore
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** manifest.json: what the file is, so restore can tell a backup from any other zip. */
@Serializable
data class BackupManifest(
    val format: String = FORMAT,
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String,
    val createdAt: String,
    val collections: Int,
    val cards: Long,
    val photos: Int,
) {
    companion object {
        const val FORMAT = "tcgcollectiontracker-backup"
        const val SCHEMA_VERSION = 1
    }
}

/** data.json: the collections with every stack, price and photo reference, and the settings. */
@Serializable
data class BackupData(
    val collections: List<CollectionJson>,
    val settings: BackupSettings,
)

@Serializable
data class BackupSettings(val currency: String? = null)

/** Why a file can't be restored, each with its own message in the app. */
class BackupException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason {
        /** Not a zip, or a zip without our manifest. */
        NOT_A_BACKUP,
        /** Made by a newer version of the app, with a shape this one doesn't know. */
        TOO_NEW,
        /** Our manifest, but the data is missing or broken. */
        DAMAGED,
        /** Restoring it would take a collection or a card game past its card limit. */
        OVER_LIMIT,
    }
}

/** A backup that was read and checked, ready to restore. [open] reads the file again for its photos. */
class BackupContents(val manifest: BackupManifest, val data: BackupData, internal val open: () -> InputStream) {
    val collections: Int get() = data.collections.size
    val cards: Long get() = data.collections.sumOf { c -> c.entries.sumOf { it.quantity.toLong() } }
}

/** How restoring treats what is already on the phone. */
enum class RestoreMode {
    /** Delete every collection on the phone, then put back the backup's. */
    REPLACE,
    /**
     * Keep what is on the phone and add the backup to it. A collection already on the phone (the
     * same one, by id) gets the backup's cards added; copies of the same printing, language,
     * finish and condition add their quantities. A stack already on the phone (by id) is skipped,
     * so merging a backup back into the phone it came from changes nothing.
     */
    MERGE,
}

data class RestoreResult(val collections: Int, val cards: Long)

/**
 * Backs up everything to a zip and restores it: manifest.json, data.json and photos/ with the
 * scan photos. Restored collections belong to the signed-in account, so they sync; signed out,
 * they stay on the phone until the app offers to upload them after signing in.
 */
class BackupService(
    private val repository: CollectionRepository,
    private val images: ImageStore,
    private val preferences: PricePreferences,
    private val appVersion: String,
    private val clock: () -> Instant = Instant::now,
    /** Runs a restore with sync on hold (SyncEngine.pauseWhile), so the cloud never sees it half-done. */
    private val exclusive: suspend (suspend () -> RestoreResult) -> RestoreResult = { it() },
) {
    suspend fun backup(out: OutputStream): BackupManifest {
        val photos = linkedMapOf<String, ByteArray>()
        // Puts the photo at [path] in the backup as photos/<stack>-<side>; null when it is gone.
        suspend fun photo(entryId: String, side: String, path: String?): String? {
            val bytes = path?.let { images.read(it) } ?: return null
            val name = "photos/$entryId-$side.${path.substringAfterLast('.', "webp")}"
            photos[name] = bytes
            return name
        }
        val docs = repository.observeCollections().first().map { c ->
            val entries = repository.entries(c.id)
            CollectionsJson.collection(c, emptyList(), withPhotos = false).copy(
                entries = entries.map { e ->
                    CollectionsJson.entry(e, withPhotos = false).copy(
                        frontImage = photo(e.owned.id, "front", e.owned.frontImagePath),
                        backImage = photo(e.owned.id, "back", e.owned.backImagePath),
                    )
                },
            )
        }
        val data = BackupData(docs, BackupSettings(preferences.currency.first()))
        val manifest = BackupManifest(
            appVersion = appVersion,
            createdAt = clock().toString(),
            collections = docs.size,
            cards = docs.sumOf { c -> c.entries.sumOf { it.quantity.toLong() } },
            photos = photos.size,
        )
        val zip = ZipOutputStream(out)
        fun put(name: String, bytes: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
        put(MANIFEST, CollectionsJson.json.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
        put(DATA, CollectionsJson.json.encodeToString(BackupData.serializer(), data).toByteArray())
        photos.forEach { (name, bytes) -> put(name, bytes) }
        zip.finish()
        out.flush()
        return manifest
    }

    /**
     * Reads and checks the file [open] opens; throws [BackupException] when it can't be restored.
     * Photos are only checked for being there: restore reads them, one at a time.
     */
    fun read(open: () -> InputStream): BackupContents {
        val files = mutableMapOf<String, ByteArray>()
        val names = mutableSetOf<String>()
        try {
            ZipInputStream(open()).use { zip ->
                var count = 0
                var total = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    // Zip bombs: too many entries, or too much data once unpacked.
                    if (++count > MAX_ENTRIES) throw BackupException(BackupException.Reason.DAMAGED)
                    if (entry.isDirectory) continue
                    names += entry.name
                    total += if (entry.name == MANIFEST || entry.name == DATA) {
                        zip.readLimited(MAX_JSON).also { files[entry.name] = it }.size.toLong()
                    } else {
                        zip.skipLimited(MAX_PHOTO)
                    }
                    if (total > MAX_TOTAL) throw BackupException(BackupException.Reason.DAMAGED)
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, e)
        }
        val manifestBytes = files[MANIFEST] ?: throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        val manifest = try {
            CollectionsJson.json.decodeFromString(BackupManifest.serializer(), manifestBytes.toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, e)
        } catch (e: IllegalArgumentException) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, e)
        }
        if (manifest.format != BackupManifest.FORMAT) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        if (manifest.schemaVersion > BackupManifest.SCHEMA_VERSION) throw BackupException(BackupException.Reason.TOO_NEW)
        val data = try {
            val bytes = files[DATA] ?: throw BackupException(BackupException.Reason.DAMAGED)
            CollectionsJson.json.decodeFromString(BackupData.serializer(), bytes.toString(Charsets.UTF_8)).also { check(it) }
        } catch (e: BackupException) {
            throw e
        } catch (e: LimitExceededException) {
            throw BackupException(BackupException.Reason.OVER_LIMIT, e)
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.DAMAGED, e)
        }
        val missing = data.photoNames() - names
        if (missing.isNotEmpty()) throw BackupException(BackupException.Reason.DAMAGED)
        return BackupContents(manifest, data, open)
    }

    private fun BackupData.photoNames(): Set<String> =
        collections.flatMap { c -> c.entries.flatMap { listOfNotNull(it.frontImage, it.backImage) } }.toSet()

    /** Reads past the current entry, counting its bytes; throws when it is larger than [max]. */
    private fun ZipInputStream.skipLimited(max: Int): Long {
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            size += n
            if (size > max) throw BackupException(BackupException.Reason.DAMAGED)
        }
        return size
    }

    private fun ZipInputStream.readLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > max) throw BackupException(BackupException.Reason.DAMAGED)
        }
        return out.toByteArray()
    }

    /**
     * Throws when the data would fail to restore or breaks a limit: bad times or prices, repeated
     * or malformed ids, texts that are too long, photo names that aren't ours, quantities or
     * totals over the limits.
     */
    private fun check(data: BackupData) {
        val collectionIds = data.collections.map { it.id }
        val entryIds = data.collections.flatMap { c -> c.entries.map { it.id } }
        require(collectionIds.toSet().size == collectionIds.size && entryIds.toSet().size == entryIds.size) { "repeated ids" }
        require((collectionIds + entryIds).all(StoredData::isId)) { "malformed id" }
        val perGame = mutableMapOf<GameId, Long>()
        for (c in data.collections) {
            require(c.name.length <= Limits.COLLECTION_NAME) { "collection name too long" }
            c.toCollection()
            for (e in c.entries) {
                require(e.quantity in 1..Limits.MAX_QUANTITY) { "quantity out of range" }
                require(e.card.game == c.game) { "card of another game" }
                StoredData.checkCard(e.card)
                listOfNotNull(e.frontImage, e.backImage).forEach { require(PHOTO_NAME.matches(it)) { "unexpected photo name" } }
                e.toOwned(c.id)
                e.prices.forEach { it.toQuote(e.card.game) }
            }
            if (c.entries.size > Limits.COLLECTION_ENTRIES) throw LimitExceededException(LimitExceededException.Limit.COLLECTION_ENTRIES, 0)
            perGame[c.game] = (perGame[c.game] ?: 0L) + c.entries.size
        }
        if (perGame.values.any { it > Limits.GAME_ENTRIES }) throw LimitExceededException(LimitExceededException.Limit.GAME_ENTRIES, 0)
    }

    /**
     * Throws [LimitExceededException] before anything changes when restoring would take a
     * collection or a game past its limit (counting what stays on the phone when merging).
     */
    private suspend fun checkLimits(contents: BackupContents, mode: RestoreMode) {
        val perCollection = mutableMapOf<String, Long>()
        val perGame = mutableMapOf<GameId, Long>()
        if (mode == RestoreMode.MERGE) {
            for (c in repository.observeCollections().first()) {
                val entries = repository.entriesInCollection(c.id).toLong()
                perCollection[c.id] = entries
                perGame[c.game] = (perGame[c.game] ?: 0L) + entries
            }
        }
        for (c in contents.data.collections) {
            for (e in c.entries) {
                if (mode == RestoreMode.MERGE && repository.entry(e.id) != null) continue
                if (mode == RestoreMode.MERGE) {
                    // Copies of a card already on the phone join its entry: no new entry.
                    val stack = repository.findStack(e.toOwned(c.id, front = null, back = null).stackKey)
                    if (stack != null) { EntryLimits.checkQuantity(stack.quantity, e.quantity); continue }
                }
                perCollection[c.id] = (perCollection[c.id] ?: 0L) + 1
                perGame[c.game] = (perGame[c.game] ?: 0L) + 1
            }
        }
        perCollection.values.maxOrNull()?.takeIf { it > Limits.COLLECTION_ENTRIES }?.let {
            throw LimitExceededException(LimitExceededException.Limit.COLLECTION_ENTRIES, 0)
        }
        perGame.values.maxOrNull()?.takeIf { it > Limits.GAME_ENTRIES }?.let {
            throw LimitExceededException(LimitExceededException.Limit.GAME_ENTRIES, 0)
        }
    }

    /** Restores [contents]; throws [BackupException] with [BackupException.Reason.OVER_LIMIT] before changing anything when it wouldn't fit. */
    suspend fun restore(contents: BackupContents, mode: RestoreMode): RestoreResult = exclusive {
        try {
            checkLimits(contents, mode)
        } catch (e: LimitExceededException) {
            throw BackupException(BackupException.Reason.OVER_LIMIT, e)
        }
        restoreNow(contents, mode)
    }

    private suspend fun restoreNow(contents: BackupContents, mode: RestoreMode): RestoreResult {
        // Photos first: if the file breaks while reading them, nothing on the phone has changed yet.
        val photos = savePhotos(contents)
        if (mode == RestoreMode.REPLACE) {
            val restoring = contents.data.collections.map { it.id }.toSet()
            for (c in repository.observeCollections().first()) {
                val entries = repository.entries(c.id)
                val photos = entries.flatMap { listOfNotNull(it.owned.frontImagePath, it.owned.backImagePath) }
                // A collection the backup puts back keeps its id, so its own deletion mark is
                // cleared again. Remove its cards one by one: each gets a deletion mark, so cards
                // the backup doesn't have are deleted in the cloud too instead of syncing back.
                if (c.id in restoring) entries.forEach { repository.removeCard(it.owned.id) }
                repository.deleteCollection(c.id)
                photos.distinct().forEach { deleteQuietly(it) }
            }
            contents.data.settings.currency?.let { preferences.setCurrency(it) }
        }
        val used = mutableSetOf<String>()
        var cards = 0L
        try {
            for (c in contents.data.collections) {
                if (repository.collection(c.id) == null) repository.restoreCollection(c.toCollection())
                for (e in c.entries) cards += restoreEntry(c.id, e, photos, used)
            }
        } finally {
            // Photos of stacks that were skipped, or already had their own.
            (photos.values - used).forEach { deleteQuietly(it) }
        }
        return RestoreResult(contents.collections, cards)
    }

    /** Copies the backup's photos into the image store; returns where each went. */
    private suspend fun savePhotos(contents: BackupContents): Map<String, String> {
        val wanted = contents.data.photoNames()
        val saved = mutableMapOf<String, String>()
        try {
            ZipInputStream(contents.open()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name in wanted && entry.name !in saved) {
                        saved[entry.name] = images.save(zip.readLimited(MAX_PHOTO), entry.name.substringAfterLast('.', "webp"))
                    }
                }
            }
        } catch (e: Exception) {
            saved.values.forEach { deleteQuietly(it) }
            throw if (e is BackupException || e is CancellationException) e else BackupException(BackupException.Reason.DAMAGED, e)
        }
        return saved
    }

    /** Restores one stack; returns how many copies were added. */
    private suspend fun restoreEntry(collectionId: String, e: EntryJson, photos: Map<String, String>, used: MutableSet<String>): Int {
        fun photo(name: String?): String? = name?.let { photos[it] }?.also { used += it }
        if (repository.entry(e.id) != null) return 0
        val owned = e.toOwned(collectionId, front = null, back = null)
        val existing = repository.findStack(owned.stackKey)
        if (existing != null) {
            repository.updateCard(
                existing.copy(
                    quantity = existing.quantity + owned.quantity,
                    frontImagePath = existing.frontImagePath ?: photo(e.frontImage),
                    backImagePath = existing.backImagePath ?: photo(e.backImage),
                )
            )
            val prices = repository.entry(existing.id)?.prices.orEmpty()
            for (quote in e.prices.map { it.toQuote(e.card.game) }) {
                val current = prices[quote.brokerId]
                if (current == null || current.fetchedAt < quote.fetchedAt) repository.savePrice(existing.id, quote)
            }
        } else {
            repository.addCard(owned.copy(frontImagePath = photo(e.frontImage), backImagePath = photo(e.backImage)), e.card)
            e.prices.forEach { repository.savePrice(e.id, it.toQuote(e.card.game)) }
        }
        return owned.quantity
    }

    private suspend fun deleteQuietly(path: String) {
        try { images.delete(path) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    companion object {
        const val MANIFEST = "manifest.json"
        const val DATA = "data.json"
        /** Far above any real collection; they guard against zip bombs. */
        const val MAX_JSON = 256 * 1024 * 1024
        const val MAX_PHOTO = 32 * 1024 * 1024
        const val MAX_ENTRIES = 500_000
        const val MAX_TOTAL = 8L * 1024 * 1024 * 1024
        /** The only photo names a backup holds: photos/<stack id>-front|back.<image type>. */
        private val PHOTO_NAME = Regex("""photos/[A-Za-z0-9_-]{1,64}-(front|back)\.(webp|jpg|jpeg|png)""")
    }
}
