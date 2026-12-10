package app.tcgcollectiontracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** The queries sync needs: what changed locally, and storing what changed in the cloud. */
@Dao
interface SyncDao {
    @Query("SELECT updated_at FROM collections WHERE id = :id")
    suspend fun collectionUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM owned_cards WHERE id = :id")
    suspend fun entryUpdatedAt(id: String): Long?

    @Query("SELECT deleted_at FROM sync_tombstones WHERE id = :id")
    suspend fun tombstoneAt(id: String): Long?

    @Query("DELETE FROM sync_tombstones WHERE id = :id")
    suspend fun clearTombstone(id: String)

    @Insert
    suspend fun insertCollection(entity: CollectionEntity)

    @Query(
        """UPDATE collections SET name = :name, game = :game, created_at = :createdAt, updated_at = :updatedAt,
           owner_uid = :owner, local_only = 0, dirty = 0 WHERE id = :id"""
    )
    suspend fun updateRemoteCollection(id: String, name: String, game: String, createdAt: Long, updatedAt: Long, owner: String)

    @Query("SELECT * FROM owned_cards WHERE id = :id")
    suspend fun entry(id: String): OwnedCardEntity?

    @Insert
    suspend fun insertEntry(entity: OwnedCardEntity)

    @Query(
        """UPDATE owned_cards SET collection_id = :collectionId, printing_id = :printingId, language = :language,
           condition = :condition, finish = :finish, quantity = :quantity, added_at = :addedAt, card_json = :cardJson,
           card_name = :cardName, updated_at = :updatedAt, dirty = 0 WHERE id = :id"""
    )
    suspend fun updateRemoteEntry(
        id: String, collectionId: String, printingId: String, language: String, condition: String, finish: String,
        quantity: Int, addedAt: Long, cardJson: String, cardName: String, updatedAt: Long,
    )

    /** A changed printing has other prices. */
    @Query("DELETE FROM prices WHERE owned_card_id = :id")
    suspend fun deletePrices(id: String)

    @Query("SELECT front_image FROM owned_cards WHERE collection_id = :collectionId AND front_image IS NOT NULL UNION SELECT back_image FROM owned_cards WHERE collection_id = :collectionId AND back_image IS NOT NULL")
    suspend fun collectionPhotos(collectionId: String): List<String>

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: String)

    @Query("DELETE FROM owned_cards WHERE id = :id")
    suspend fun deleteEntry(id: String)

    @Query("SELECT * FROM collections WHERE owner_uid = :uid AND dirty = 1")
    suspend fun dirtyCollections(uid: String): List<CollectionEntity>

    @Query(
        """SELECT o.* FROM owned_cards o JOIN collections c ON c.id = o.collection_id
           WHERE c.owner_uid = :uid AND o.dirty = 1"""
    )
    suspend fun dirtyEntries(uid: String): List<OwnedCardEntity>

    @Query("SELECT * FROM sync_tombstones WHERE owner_uid = :uid")
    suspend fun tombstones(uid: String): List<TombstoneEntity>

    @Query(
        """SELECT (SELECT COUNT(*) FROM collections WHERE owner_uid = :uid AND dirty = 1)
           + (SELECT COUNT(*) FROM owned_cards o JOIN collections c ON c.id = o.collection_id WHERE c.owner_uid = :uid AND o.dirty = 1)
           + (SELECT COUNT(*) FROM sync_tombstones WHERE owner_uid = :uid)"""
    )
    fun observePendingCount(uid: String): Flow<Int>

    @Query("UPDATE collections SET dirty = 0 WHERE id = :id AND updated_at = :updatedAt")
    suspend fun collectionPushed(id: String, updatedAt: Long)

    @Query("UPDATE owned_cards SET dirty = 0 WHERE id = :id AND updated_at = :updatedAt")
    suspend fun entryPushed(id: String, updatedAt: Long)

    @Query("DELETE FROM sync_tombstones WHERE id = :id AND deleted_at = :deletedAt")
    suspend fun tombstonePushed(id: String, deletedAt: Long)

    @Query("SELECT COUNT(*) FROM collections WHERE owner_uid IS NULL AND local_only = 0")
    fun observeUnclaimedCount(): Flow<Int>

    @Query("UPDATE owned_cards SET dirty = 1 WHERE collection_id IN (SELECT id FROM collections WHERE owner_uid IS NULL AND local_only = 0)")
    suspend fun markUnclaimedEntriesDirty()

    @Query("UPDATE collections SET owner_uid = :uid, dirty = 1 WHERE owner_uid IS NULL AND local_only = 0")
    suspend fun claimUnclaimed(uid: String)

    @Query("UPDATE collections SET local_only = 1 WHERE owner_uid IS NULL")
    suspend fun keepUnclaimedLocal()

    @Query("UPDATE collections SET owner_uid = NULL, local_only = 0, dirty = 1 WHERE owner_uid = :uid")
    suspend fun releaseCollections(uid: String)

    @Query("DELETE FROM sync_tombstones WHERE owner_uid = :uid")
    suspend fun clearTombstones(uid: String)
}
