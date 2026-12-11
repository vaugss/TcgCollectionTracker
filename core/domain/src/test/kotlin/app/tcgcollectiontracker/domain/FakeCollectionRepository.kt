package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.*
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeCollectionRepository : CollectionRepository {
    val collections = MutableStateFlow<List<CardCollection>>(emptyList())
    val owned = MutableStateFlow<List<OwnedCard>>(emptyList())
    val cards = mutableMapOf<String, Card>()
    val prices = mutableMapOf<String, Map<String, PriceQuote>>()
    private var seq = 0

    override fun observeCollections(): Flow<List<CardCollection>> = collections
    override fun observeEntries(collectionId: String): Flow<List<CollectionEntry>> =
        owned.map { list -> list.filter { it.collectionId == collectionId }.map(::entry) }
    override suspend fun collection(id: String) = collections.value.firstOrNull { it.id == id }
    override suspend fun entries(collectionId: String) =
        owned.value.filter { it.collectionId == collectionId }.map(::entry)

    override suspend fun createCollection(name: String, game: GameId) =
        CardCollection("c${++seq}", name, game, Instant.EPOCH).also { collections.value += it }
    override suspend fun restoreCollection(collection: CardCollection) {
        require(collections.value.none { it.id == collection.id }) { "duplicate collection ${collection.id}" }
        collections.value += collection
    }
    override suspend fun renameCollection(id: String, name: String) {
        collections.value = collections.value.map { if (it.id == id) it.copy(name = name) else it }
    }
    override suspend fun deleteCollection(id: String) {
        collections.value = collections.value.filterNot { it.id == id }
        owned.value = owned.value.filterNot { it.collectionId == id }
    }
    override suspend fun findStack(key: StackKey) = owned.value.firstOrNull { it.stackKey == key }
    override suspend fun addCard(owned: OwnedCard, card: Card) {
        cards[card.printingId] = card
        this.owned.value += owned
    }
    override suspend fun updateCard(owned: OwnedCard) {
        this.owned.value = this.owned.value.map { if (it.id == owned.id) owned else it }
    }
    override suspend fun entry(ownedId: String) = owned.value.firstOrNull { it.id == ownedId }?.let(::entry)
    override suspend fun replacePrinting(ownedId: String, card: Card) {
        cards[card.printingId] = card
        owned.value = owned.value.map { if (it.id == ownedId) it.copy(printingId = card.printingId) else it }
        prices.remove(ownedId)
    }
    override suspend fun removeCard(ownedId: String) {
        owned.value = owned.value.filterNot { it.id == ownedId }
    }
    override suspend fun savePrice(ownedId: String, quote: PriceQuote) {
        prices[ownedId] = prices[ownedId].orEmpty() + (quote.brokerId to quote)
    }

    override suspend fun entriesInCollection(collectionId: String) =
        owned.value.count { it.collectionId == collectionId }
    override suspend fun entriesInGame(game: GameId): Int {
        val ids = collections.value.filter { it.game == game }.map { it.id }.toSet()
        return owned.value.count { it.collectionId in ids } + (otherEntries[game] ?: 0)
    }
    /** Entries of a game counted as if they were in other collections (to test big totals quickly). */
    val otherEntries = mutableMapOf<GameId, Int>()
    /** Copies (sum of quantities) in a collection, for tests. */
    fun copiesIn(collectionId: String): Long = owned.value.filter { it.collectionId == collectionId }.sumOf { it.quantity.toLong() }

    private fun entry(o: OwnedCard) = CollectionEntry(o, cards.getValue(o.printingId), prices[o.id].orEmpty())
}

fun testCard(
    id: String = "p1",
    game: GameId = GameId.MTG,
    finishes: Set<Finish> = setOf(Finish.NONFOIL, Finish.FOIL),
) = CardSnapshot(
    game = game, printingId = id, name = "Sol Ring", setCode = "cmm", setName = "Commander Masters",
    collectorNumber = "410", finishes = finishes,
)
