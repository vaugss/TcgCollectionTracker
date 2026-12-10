package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.feature.CopyOptions

/** One row of a continuous scan: a kind of copy, its first photo and how many were scanned. */
data class SessionCard<P>(
    val id: Int,
    val photo: P,
    val card: Card,
    val options: CopyOptions,
    /** The scan's other likely printings, to switch to while reviewing. */
    val candidates: List<Card> = emptyList(),
) {
    val key: SessionKey get() = SessionKey(card.printingId, options.language, options.condition, options.finish)
}

/** Same printing (set and number), language, finish and condition: the same kind of copy. */
data class SessionKey(val printingId: String, val language: Lang, val condition: Condition, val finish: Finish)

/**
 * The cards of a continuous scan, one row per kind of copy. Whatever is added or edited is
 * checked against the other rows, so the same copy scanned twice is one row with quantity 2.
 */
data class ScanSession<P>(val cards: List<SessionCard<P>> = emptyList(), private val nextId: Int = 0) {
    val totalCards: Int get() = cards.sumOf { it.options.quantity }

    /** The quantity already in the list for this kind of copy, or null if it isn't there yet. */
    fun quantityOf(card: Card, options: CopyOptions): Int? =
        cards.firstOrNull { it.key == SessionKey(card.printingId, options.language, options.condition, options.finish) }
            ?.options?.quantity

    /** Adds a scanned card; returns the session and the row it ended up in (maybe an earlier one). */
    fun add(photo: P, card: Card, options: CopyOptions, candidates: List<Card>): Pair<ScanSession<P>, SessionCard<P>> {
        val new = SessionCard(nextId, photo, card, options, candidates)
        val same = cards.firstOrNull { it.key == new.key }
        if (same == null) return ScanSession(cards + new, nextId + 1) to new
        val merged = same.copy(options = same.options.copy(quantity = same.options.quantity + options.quantity))
        return ScanSession(cards.map { if (it.id == same.id) merged else it }, nextId + 1) to merged
    }

    /**
     * Replaces row [id] with [card] and [options]. If that makes it the same as another row, the
     * two become one (the earlier row, quantities added up); returns the id of the row it is in.
     */
    fun update(id: Int, card: Card, options: CopyOptions): Pair<ScanSession<P>, Int?> {
        val old = cards.firstOrNull { it.id == id } ?: return this to null
        val changed = old.copy(card = card, options = options)
        val same = cards.firstOrNull { it.id != id && it.key == changed.key }
            ?: return copy(cards = cards.map { if (it.id == id) changed else it }) to id
        val merged = same.copy(options = same.options.copy(quantity = same.options.quantity + options.quantity))
        return copy(cards = cards.mapNotNull { when (it.id) { id -> null; same.id -> merged; else -> it } }) to same.id
    }

    fun remove(id: Int) = copy(cards = cards.filterNot { it.id == id })
}
