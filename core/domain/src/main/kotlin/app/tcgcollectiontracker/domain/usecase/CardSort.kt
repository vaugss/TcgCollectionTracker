package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.CollectionEntry

/** What a collection's card list is ordered by. */
enum class SortKey(
    /** The direction picked first: the most useful one (priciest and rarest first, newest first). */
    val descendingByDefault: Boolean,
) {
    ADDED(true), NAME(false), SET(false), PRICE(true), RARITY(true), COLOR(false), COST(false);

    /** Keys [traits] can sort by: no color or cost sort for a game that has none. */
    companion object {
        fun available(traits: GameTraits): List<SortKey> = entries.filter {
            when (it) {
                COLOR -> traits.colorLabelKey != null
                COST -> traits.costLabelKey != null
                else -> true
            }
        }
    }
}

data class CardSort(val key: SortKey = SortKey.NAME, val descending: Boolean = key.descendingByDefault) {
    /** Picking [next]: the same key turns the direction around, another starts in its usual one. */
    fun select(next: SortKey) = if (next == key) copy(descending = !descending) else CardSort(next)

    /** Saved form, "PRICE:desc". */
    fun encode() = "${key.name}:${if (descending) "desc" else "asc"}"

    companion object {
        fun decode(s: String?): CardSort? {
            val (k, d) = s?.split(':')?.takeIf { it.size == 2 } ?: return null
            val key = SortKey.entries.firstOrNull { it.name == k } ?: return null
            return CardSort(key, d == "desc")
        }
    }
}

/**
 * Orders collection entries by a [CardSort]. Cards missing the value sorted by (no price in the
 * currency, no rarity, no color) come last in either direction. Ties go by name, then set and
 * collector number, so the order never jumps around.
 */
object CardSorter {
    fun sort(entries: List<CollectionEntry>, sort: CardSort, currency: String, traits: GameTraits): List<CollectionEntry> {
        val tieBreak = compareBy<CollectionEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.card.printedName ?: it.card.name }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.card.setCode }
            .then(collectorNumberOrder)
            .thenBy { it.owned.id }
        val primary: Comparator<CollectionEntry> = when (sort.key) {
            SortKey.ADDED -> directed(sort.descending) { it.owned.addedAt }
            SortKey.NAME -> directed(sort.descending, String.CASE_INSENSITIVE_ORDER) { it.card.printedName ?: it.card.name }
            SortKey.SET -> {
                val bySet = compareBy<CollectionEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.card.setName }.then(collectorNumberOrder)
                if (sort.descending) bySet.reversed() else bySet
            }
            SortKey.PRICE -> directed(sort.descending) { it.priceIn(currency)?.price?.amountMinor }
            SortKey.RARITY -> directed(sort.descending) { e -> traits.rarityRank(e.card.rarity).takeIf { it >= 0 } }
            SortKey.COLOR -> {
                val byGroup = directed<Int>(sort.descending) { e ->
                    traits.colorGroup(e.card)?.let { g -> traits.colorOrder.indexOf(g).let { if (it < 0) traits.colorOrder.size else it } }
                }
                byGroup.then(directed(false, String.CASE_INSENSITIVE_ORDER) { traits.colorTieBreak(it.card) })
                    .then(directed(false) { traits.cost(it.card) })
            }
            SortKey.COST -> directed(sort.descending) { traits.cost(it.card) }
        }
        return entries.sortedWith(primary.then(tieBreak))
    }

    /** Collector numbers in number order ("9" before "10"), letters after ("10a"). */
    private val collectorNumberOrder = compareBy<CollectionEntry> { it.card.collectorNumber.takeWhile(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }
        .thenBy { it.card.collectorNumber }

    /** By [value] in the given direction, entries without one last either way. */
    private fun <T : Comparable<T>> directed(descending: Boolean, value: (CollectionEntry) -> T?): Comparator<CollectionEntry> =
        directed(descending, naturalOrder(), value)

    private fun <T> directed(descending: Boolean, order: Comparator<in T>, value: (CollectionEntry) -> T?): Comparator<CollectionEntry> {
        val o: Comparator<in T> = if (descending) order.reversed() else order
        return Comparator { a, b ->
            val x = value(a); val y = value(b)
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                else -> o.compare(x, y)
            }
        }
    }
}
