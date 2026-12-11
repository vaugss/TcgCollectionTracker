package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.Money

/**
 * Totals a collection in one currency (quantity x last known price in that currency).
 * Cards with no price in it are counted as unpriced, never converted from another currency.
 */
object CollectionValue {
    data class Summary(val total: Money?, val cardCount: Long, val unpricedCount: Long)

    fun of(entries: List<CollectionEntry>, currency: String): Summary {
        var total: Money? = null
        var unpriced = 0L
        for (e in entries) {
            val price = e.priceIn(currency)?.price
            if (price == null) { unpriced += e.owned.quantity; continue }
            val line = price * e.owned.quantity
            total = total?.plus(line) ?: line
        }
        return Summary(total, entries.sumOf { it.owned.quantity.toLong() }, unpriced)
    }
}
