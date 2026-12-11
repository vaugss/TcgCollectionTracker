package app.tcgcollectiontracker.domain.collection

import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.CardCollection
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.OwnedCard
import app.tcgcollectiontracker.domain.model.PriceQuote
import app.tcgcollectiontracker.domain.model.StackKey
import kotlinx.coroutines.flow.Flow

/** Local source of truth for collections. Implemented with Room on Android. */
interface CollectionRepository {
    fun observeCollections(): Flow<List<CardCollection>>
    fun observeEntries(collectionId: String): Flow<List<CollectionEntry>>
    suspend fun collection(id: String): CardCollection?
    suspend fun entries(collectionId: String): List<CollectionEntry>
    suspend fun entry(ownedId: String): CollectionEntry?

    suspend fun createCollection(name: String, game: GameId): CardCollection
    /** Puts back a collection from a backup, keeping its id and creation time. */
    suspend fun restoreCollection(collection: CardCollection)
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

    /** Entries (different cards; copies of one count once) in collection [collectionId]. */
    suspend fun entriesInCollection(collectionId: String): Int

    /** Entries in every collection of [game]. */
    suspend fun entriesInGame(game: GameId): Int
}
