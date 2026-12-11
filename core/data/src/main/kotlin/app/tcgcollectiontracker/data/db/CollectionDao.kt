package app.tcgcollectiontracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY game, name COLLATE NOCASE")
    fun observeCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections WHERE id = :id")
    suspend fun collection(id: String): CollectionEntity?

    @Insert
    suspend fun insertCollection(entity: CollectionEntity)

    @Query("UPDATE collections SET name = :name, updated_at = :at, dirty = 1 WHERE id = :id")
    suspend fun renameCollection(id: String, name: String, at: Long)

    /** The account [id] syncs to, or null when it stays on this phone (or doesn't exist). */
    @Query("SELECT owner_uid FROM collections WHERE id = :id")
    suspend fun ownerOf(id: String): String?

    @Upsert
    suspend fun saveTombstone(tombstone: TombstoneEntity)

    /** Forgets that [id] was deleted: it exists again (put back from a backup). */
    @Query("DELETE FROM sync_tombstones WHERE id = :id")
    suspend fun clearTombstone(id: String)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: String)

    @Transaction
    @Query("SELECT * FROM owned_cards WHERE collection_id = :collectionId ORDER BY card_name COLLATE NOCASE")
    fun observeOwned(collectionId: String): Flow<List<OwnedWithPrices>>

    @Transaction
    @Query("SELECT * FROM owned_cards WHERE collection_id = :collectionId ORDER BY card_name COLLATE NOCASE")
    suspend fun owned(collectionId: String): List<OwnedWithPrices>

    @Transaction
    @Query("SELECT * FROM owned_cards WHERE id = :id")
    suspend fun ownedById(id: String): OwnedWithPrices?

    @Query(
        """SELECT * FROM owned_cards WHERE collection_id = :collectionId AND printing_id = :printingId
           AND language = :language AND condition = :condition AND finish = :finish
           ORDER BY added_at LIMIT 1"""
    )
    suspend fun findStack(collectionId: String, printingId: String, language: String, condition: String, finish: String): OwnedCardEntity?

    @Insert
    suspend fun insertOwned(entity: OwnedCardEntity)

    @Update
    suspend fun updateOwned(entity: OwnedCardEntity)

    @Query(
        """UPDATE owned_cards SET printing_id = :printingId, card_json = :cardJson, card_name = :cardName,
           updated_at = :at, dirty = 1 WHERE id = :id"""
    )
    suspend fun updatePrinting(id: String, printingId: String, cardJson: String, cardName: String, at: Long)

    @Query("DELETE FROM prices WHERE owned_card_id = :ownedId")
    suspend fun deletePrices(ownedId: String)

    /** Another printing has other prices, so the old ones go. */
    @Transaction
    suspend fun replacePrinting(id: String, printingId: String, cardJson: String, cardName: String, at: Long) {
        updatePrinting(id, printingId, cardJson, cardName, at)
        deletePrices(id)
    }

    @Query("SELECT COALESCE(SUM(quantity), 0) FROM owned_cards WHERE collection_id = :collectionId")
    suspend fun copiesInCollection(collectionId: String): Int

    @Query("SELECT COALESCE(SUM(o.quantity), 0) FROM owned_cards o JOIN collections c ON c.id = o.collection_id WHERE c.game = :game")
    suspend fun copiesInGame(game: String): Int

    @Query("DELETE FROM owned_cards WHERE id = :id")
    suspend fun deleteOwned(id: String)

    @Upsert
    suspend fun savePrice(price: PriceEntity)
}
