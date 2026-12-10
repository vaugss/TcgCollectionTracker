package app.tcgcollectiontracker.data

import androidx.room.withTransaction
import app.tcgcollectiontracker.data.db.CollectionEntity
import app.tcgcollectiontracker.data.db.OwnedCardEntity
import app.tcgcollectiontracker.data.db.SyncDao
import app.tcgcollectiontracker.data.db.TcgCollectionTrackerDatabase
import app.tcgcollectiontracker.domain.sync.PendingChanges
import app.tcgcollectiontracker.domain.sync.SyncCollection
import app.tcgcollectiontracker.domain.sync.SyncEntry
import app.tcgcollectiontracker.domain.sync.SyncStore
import app.tcgcollectiontracker.domain.sync.Tombstone
import kotlinx.coroutines.flow.Flow

/** [SyncStore] on the Room database. */
class RoomSyncStore(private val db: TcgCollectionTrackerDatabase) : SyncStore {
    private val dao: SyncDao = db.syncDao()

    override suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }

    override suspend fun collectionUpdatedAt(id: String) = dao.collectionUpdatedAt(id)
    override suspend fun entryUpdatedAt(id: String) = dao.entryUpdatedAt(id)
    override suspend fun tombstoneAt(id: String) = dao.tombstoneAt(id)
    override suspend fun clearTombstone(id: String) = dao.clearTombstone(id)

    override suspend fun saveRemoteCollection(uid: String, collection: SyncCollection) {
        if (dao.collectionUpdatedAt(collection.id) == null) {
            dao.insertCollection(
                CollectionEntity(
                    id = collection.id, name = collection.name, game = collection.game, createdAt = collection.createdAt,
                    updatedAt = collection.updatedAt, ownerUid = uid, dirty = false,
                )
            )
        } else {
            dao.updateRemoteCollection(collection.id, collection.name, collection.game, collection.createdAt, collection.updatedAt, uid)
        }
    }

    override suspend fun saveRemoteEntry(entry: SyncEntry) {
        val current = dao.entry(entry.id)
        if (current == null) {
            dao.insertEntry(
                OwnedCardEntity(
                    id = entry.id, collectionId = entry.collectionId, printingId = entry.printingId, language = entry.language,
                    condition = entry.condition, finish = entry.finish, quantity = entry.quantity,
                    frontImagePath = null, backImagePath = null, addedAt = entry.addedAt, cardJson = entry.cardJson,
                    cardName = entry.cardName, updatedAt = entry.updatedAt, dirty = false,
                )
            )
        } else {
            dao.updateRemoteEntry(
                entry.id, entry.collectionId, entry.printingId, entry.language, entry.condition, entry.finish,
                entry.quantity, entry.addedAt, entry.cardJson, entry.cardName, entry.updatedAt,
            )
            if (current.printingId != entry.printingId) dao.deletePrices(entry.id)
        }
    }

    override suspend fun deleteCollection(id: String): List<String> {
        val photos = dao.collectionPhotos(id)
        dao.deleteCollection(id)
        return photos
    }

    override suspend fun deleteEntry(id: String): List<String> {
        val entry = dao.entry(id) ?: return emptyList()
        dao.deleteEntry(id)
        return listOfNotNull(entry.frontImagePath, entry.backImagePath)
    }

    override suspend fun pending(uid: String): PendingChanges = db.withTransaction {
        PendingChanges(
            collections = dao.dirtyCollections(uid).map {
                SyncCollection(it.id, it.name, it.game, it.createdAt, it.updatedAt)
            },
            entries = dao.dirtyEntries(uid).map {
                SyncEntry(
                    it.id, it.collectionId, it.printingId, it.language, it.condition, it.finish, it.quantity,
                    it.addedAt, it.updatedAt, it.cardJson, it.cardName,
                )
            },
            deletions = dao.tombstones(uid).map {
                Tombstone(it.id, Tombstone.Kind.valueOf(it.kind), it.collectionId, it.deletedAt)
            },
        )
    }

    override fun observePendingCount(uid: String): Flow<Int> = dao.observePendingCount(uid)

    override suspend fun markPushed(pushed: PendingChanges) = db.withTransaction {
        pushed.collections.forEach { dao.collectionPushed(it.id, it.updatedAt) }
        pushed.entries.forEach { dao.entryPushed(it.id, it.updatedAt) }
        pushed.deletions.forEach { dao.tombstonePushed(it.id, it.deletedAt) }
    }

    override fun observeUnclaimedCount(): Flow<Int> = dao.observeUnclaimedCount()

    override suspend fun claimUnclaimed(uid: String) = db.withTransaction {
        dao.markUnclaimedEntriesDirty()
        dao.claimUnclaimed(uid)
    }

    override suspend fun keepUnclaimedLocal() = dao.keepUnclaimedLocal()

    override suspend fun releaseAccount(uid: String) = db.withTransaction {
        dao.clearTombstones(uid)
        dao.releaseCollections(uid)
    }
}
