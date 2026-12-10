package app.cardvault.domain.collection

import app.cardvault.domain.model.Card
import app.cardvault.domain.model.CardCollection
import app.cardvault.domain.model.CollectionEntry
import app.cardvault.domain.model.GameId
import app.cardvault.domain.model.OwnedCard
import app.cardvault.domain.model.PriceQuote
import app.cardvault.domain.model.StackKey
import kotlinx.coroutines.flow.Flow

/** Local source of truth for collections. Implemented with Room on Android. */
interface CollectionRepository {
    fun observeCollections(): Flow<List<CardCollection>>
    fun observeEntries(collectionId: String): Flow<List<CollectionEntry>>
    suspend fun collection(id: String): CardCollection?
    suspend fun entries(collectionId: String): List<CollectionEntry>
    suspend fun entry(ownedId: String): CollectionEntry?

    suspend fun createCollection(name: String, game: GameId): CardCollection
    suspend fun renameCollection(id: String, name: String)
    suspend fun deleteCollection(id: String)

    suspend fun findStack(key: StackKey): OwnedCard?
    suspend fun addCard(owned: OwnedCard, card: Card)
    suspend fun updateCard(owned: OwnedCard)
    /** Points a stack at another printing (the wrong card was picked); its cached prices are dropped. */
    suspend fun replacePrinting(ownedId: String, card: Card)
    suspend fun removeCard(ownedId: String)
    /** Stores [quote] as the card's price from its broker, replacing that broker's previous one. */
    suspend fun savePrice(ownedId: String, quote: PriceQuote)
}
