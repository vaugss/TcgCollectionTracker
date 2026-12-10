package app.tcgcollectiontracker.domain.model

import java.time.Instant

/** A named inventory of cards from one game. A user can own several per game. */
data class CardCollection(
    val id: String,
    val name: String,
    val game: GameId,
    val createdAt: Instant,
)

/** A physical copy (or stack of identical copies) held in a collection. */
data class OwnedCard(
    val id: String,
    val collectionId: String,
    val printingId: String,
    val language: Lang,
    val condition: Condition,
    val finish: Finish,
    val quantity: Int,
    val frontImagePath: String? = null,
    val backImagePath: String? = null,
    val addedAt: Instant,
) {
    init { require(quantity > 0) { "quantity must be positive" } }

    /** Two entries with the same key are the same kind of copy and should be stacked. */
    val stackKey: StackKey get() = StackKey(collectionId, printingId, language, condition, finish)
}

data class StackKey(
    val collectionId: String,
    val printingId: String,
    val language: Lang,
    val condition: Condition,
    val finish: Finish,
)

/** What the collection list shows: the owned copy, its card data and its last known prices, by broker id. */
data class CollectionEntry(
    val owned: OwnedCard,
    val card: Card,
    val prices: Map<String, PriceQuote> = emptyMap(),
) {
    /** The most recent price in [currency], or null when no source priced it in that currency. */
    fun priceIn(currency: String): PriceQuote? =
        prices.values.filter { it.price.currency == currency }.maxByOrNull { it.fetchedAt }
}
