package app.cardvault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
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

    @Query("SELECT * FROM owned_cards WHERE collection_id = :collectionId ORDER BY card_name COLLATE NOCASE")
    fun observeOwned(collectionId: String): Flow<List<OwnedCardEntity>>

    @Query("SELECT * FROM owned_cards WHERE collection_id = :collectionId ORDER BY card_name COLLATE NOCASE")
    suspend fun owned(collectionId: String): List<OwnedCardEntity>

    @Query("SELECT * FROM owned_cards WHERE id = :id")
    suspend fun ownedById(id: String): OwnedCardEntity?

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

    @Query(
        """UPDATE owned_cards SET printing_id = :printingId, card_json = :cardJson, card_name = :cardName,
           price_minor = NULL, price_currency = NULL, price_broker = NULL, price_condition_specific = NULL,
           price_fetched_at = NULL, price_url = NULL
           WHERE id = :id"""
    )
    suspend fun replacePrinting(id: String, printingId: String, cardJson: String, cardName: String)

    @Query("DELETE FROM owned_cards WHERE id = :id")
    suspend fun deleteOwned(id: String)

    @Query(
        """UPDATE owned_cards SET price_minor = :minor, price_currency = :currency, price_broker = :broker,
           price_condition_specific = :conditionSpecific, price_fetched_at = :fetchedAt, price_url = :url
           WHERE id = :id"""
    )
    suspend fun savePrice(id: String, minor: Long, currency: String, broker: String, conditionSpecific: Boolean, fetchedAt: Long, url: String?)
}
