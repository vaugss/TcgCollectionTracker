package app.cardvault.domain.usecase

import app.cardvault.domain.model.CollectionEntry
import app.cardvault.domain.model.Money

/** Totals a collection per currency (quantity x last known price). Unpriced cards are counted separately. */
object CollectionValue {
    data class Summary(val totals: List<Money>, val cardCount: Int, val unpricedCount: Int)

    fun of(entries: List<CollectionEntry>): Summary {
        val totals = linkedMapOf<String, Money>()
        var unpriced = 0
        for (e in entries) {
            val price = e.price?.price
            if (price == null) { unpriced += e.owned.quantity; continue }
            val line = price * e.owned.quantity
            totals[price.currency] = totals[price.currency]?.plus(line) ?: line
        }
        return Summary(totals.values.toList(), entries.sumOf { it.owned.quantity }, unpriced)
    }
}
