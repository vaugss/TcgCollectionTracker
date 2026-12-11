package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.Money
import kotlin.math.ceil

/**
 * The dashboard's figures for a set of collection entries (one collection, or every collection
 * of a game), in one currency. Counts are copies (a stack of 4 counts 4). Cards with no price in
 * [Stats.currency] are left out of every value figure and counted in [Stats.unpricedCopies].
 */
object CollectionStats {
    /** One bar: a group (or [OTHER], or [NONE] for cards without one) and how many copies are in it. */
    data class Bar(val key: String, val copies: Long)

    data class Chart(val id: String, val labelKey: String, val bars: List<Bar>, val symbols: Map<String, String> = emptyMap())

    /** One part of the value: a stack's value and its share of the total (0..1). [entry] is null for "all others". */
    data class Part(val entry: CollectionEntry?, val value: Money, val share: Double)

    data class Stats(
        val currency: String,
        val copies: Long,
        val uniqueCards: Int,
        val total: Money?,
        /** Total over priced copies; null with no priced copy. */
        val averagePerCopy: Money?,
        val unpricedCopies: Long,
        val byRarity: List<Bar>,
        /** The priciest stacks by price of one copy, priciest first. */
        val mostExpensive: List<CollectionEntry>,
        /** The [TOP_PARTS] most valuable stacks (price × copies), then all others. Empty without prices. */
        val concentration: List<Part>,
        /** Share of the value held by the priciest tenth of the priced copies (0..1), or null without prices. */
        val topTenthShare: Double?,
        /** The game's breakdowns, then cards per set. */
        val charts: List<Chart>,
    ) {
        /** Share of the value in the [TOP_PARTS] most valuable stacks. */
        val topShare: Double get() = concentration.filter { it.entry != null }.sumOf { it.share }
        val topCount: Int get() = concentration.count { it.entry != null }
    }

    const val OTHER = "other"
    const val NONE = "none"
    const val TOP_PARTS = 5
    const val TOP_EXPENSIVE = 5
    /** Bars shown per chart before the rest is folded into [OTHER]. */
    const val MAX_BARS = 8

    fun of(entries: List<CollectionEntry>, currency: String, traits: GameTraits): Stats {
        val priced = entries.mapNotNull { e -> e.priceIn(currency)?.price?.let { e to it } }
        val pricedCopies = priced.sumOf { it.first.owned.quantity.toLong() }
        val total = priced.map { (e, p) -> p * e.owned.quantity }.reduceOrNull(Money::plus)
        val lines = priced.map { (e, p) -> e to p * e.owned.quantity }.sortedByDescending { it.second.amountMinor }

        val concentration = if (total == null || total.amountMinor <= 0) emptyList() else buildList {
            lines.take(TOP_PARTS).forEach { (e, v) -> add(Part(e, v, share(v, total))) }
            val rest = lines.drop(TOP_PARTS).map { it.second }.reduceOrNull(Money::plus)
            if (rest != null && rest.amountMinor > 0) add(Part(null, rest, share(rest, total)))
        }

        return Stats(
            currency = currency,
            copies = entries.sumOf { it.owned.quantity.toLong() },
            uniqueCards = entries.map { it.card.printingId }.distinct().size,
            total = total,
            averagePerCopy = total?.takeIf { pricedCopies > 0 }?.let { Money(Math.round(it.amountMinor.toDouble() / pricedCopies), currency) },
            unpricedCopies = entries.sumOf { it.owned.quantity.toLong() } - pricedCopies,
            byRarity = rarityBars(entries, traits),
            mostExpensive = priced.sortedByDescending { it.second.amountMinor }.take(TOP_EXPENSIVE).map { it.first },
            concentration = concentration,
            topTenthShare = total?.takeIf { it.amountMinor > 0 }?.let { topTenthShare(priced.map { (e, p) -> p.amountMinor to e.owned.quantity }, it.amountMinor) },
            charts = traits.breakdowns.map { chart(entries, it) } +
                Chart("sets", "breakdown_sets", ranked(entries) { it.card.setName.ifBlank { it.card.setCode } }),
        )
    }

    private fun share(part: Money, total: Money) = part.amountMinor.toDouble() / total.amountMinor

    /** Copies per rarity, from most common to rarest as the game orders them; unknown rarities after, then none. */
    fun rarityBars(entries: List<CollectionEntry>, traits: GameTraits): List<Bar> {
        val counts = entries.groupingBy { it.card.rarity?.trim()?.lowercase()?.replace('_', ' ') ?: NONE }
            .fold(0L) { n, e -> n + e.owned.quantity }
        return counts.entries
            .sortedWith(compareBy<Map.Entry<String, Long>> { (k, _) ->
                traits.rarityOrder.indexOf(k).let { if (k == NONE) Int.MAX_VALUE else if (it < 0) traits.rarityOrder.size else it }
            }.thenBy { it.key })
            .map { Bar(it.key, it.value) }
    }

    private fun chart(entries: List<CollectionEntry>, b: Breakdown): Chart {
        val bars = if (b.order != null) {
            val counts = count(entries) { b.groupOf(it.card) }
            val ordered = counts.entries.sortedBy { (k, _) -> b.order.indexOf(k).let { if (k == NONE) Int.MAX_VALUE else if (it < 0) b.order.size else it } }
            fold(ordered.map { Bar(it.key, it.value) })
        } else ranked(entries) { b.groupOf(it.card) }
        return Chart(b.id, b.labelKey, bars, b.symbols)
    }

    /** Groups by copies, most first, the smallest folded into [OTHER] past [MAX_BARS]. */
    fun ranked(entries: List<CollectionEntry>, groupOf: (CollectionEntry) -> String?): List<Bar> =
        fold(count(entries, groupOf).entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).map { Bar(it.key, it.value) })

    private fun count(entries: List<CollectionEntry>, groupOf: (CollectionEntry) -> String?) =
        entries.groupingBy { groupOf(it) ?: NONE }.fold(0L) { n, e -> n + e.owned.quantity }

    /** Keeps the first [MAX_BARS] bars (or all, if only one more), the others summed as [OTHER]. */
    fun fold(bars: List<Bar>, max: Int = MAX_BARS): List<Bar> {
        if (bars.size <= max + 1) return bars
        val keep = bars.take(max).toMutableList()
        val rest = bars.drop(max)
        val other = keep.indexOfFirst { it.key == OTHER }
        val restCopies = rest.sumOf { it.copies }
        if (other >= 0) keep[other] = keep[other].copy(copies = keep[other].copies + restCopies) else keep += Bar(OTHER, restCopies)
        return keep
    }

    /** Share of [total] held by the priciest tenth (rounded up) of the copies, given (unit price, copies) pairs. */
    fun topTenthShare(prices: List<Pair<Long, Int>>, total: Long): Double {
        val copies = prices.sumOf { it.second.toLong() }
        var left = ceil(copies / 10.0).toLong()
        var sum = 0L
        for ((price, n) in prices.sortedByDescending { it.first }) {
            if (left <= 0) break
            val take = minOf(n.toLong(), left)
            sum += price * take
            left -= take
        }
        return sum.toDouble() / total
    }
}
