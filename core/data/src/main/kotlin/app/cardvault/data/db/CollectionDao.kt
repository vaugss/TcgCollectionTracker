package app.cardvault.data.db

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

    @Query("UPDATE collections SET name = :name WHERE id = :id")
    suspend fun renameCollection(id: String, name: String)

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
           AND front_image IS NULL AND back_image IS NULL LIMIT 1"""
    )
    suspend fun findStack(collectionId: String, printingId: String, language: String, condition: String, finish: String): OwnedCardEntity?

    @Insert
    suspend fun insertOwned(entity: OwnedCardEntity)

    @Update
    suspend fun updateOwned(entity: OwnedCardEntity)

    @Query("UPDATE owned_cards SET printing_id = :printingId, card_json = :cardJson, card_name = :cardName WHERE id = :id")
    suspend fun updatePrinting(id: String, printingId: String, cardJson: String, cardName: String)

    @Query("DELETE FROM prices WHERE owned_card_id = :ownedId")
    suspend fun deletePrices(ownedId: String)

    /** Another printing has other prices, so the old ones go. */
    @Transaction
    suspend fun replacePrinting(id: String, printingId: String, cardJson: String, cardName: String) {
        updatePrinting(id, printingId, cardJson, cardName)
        deletePrices(id)
    }

    @Query("DELETE FROM owned_cards WHERE id = :id")
    suspend fun deleteOwned(id: String)

    @Upsert
    suspend fun savePrice(price: PriceEntity)
}
