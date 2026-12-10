package app.tcgcollectiontracker.domain.card

import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang

/** A game's card database (Scryfall for Magic, pokemontcg.io for Pokémon...). */
interface CardDataSource {
    val game: GameId
    /** Free-text search; returns printings, newest first. */
    suspend fun search(query: String, page: Int = 1): CardPage
    /** Exact printing by set code and collector number, optionally in a language. */
    suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang? = null): Card?
    suspend fun byId(printingId: String): Card?
    /** Every printing of a card name, for picking the right edition. */
    suspend fun printingsOf(name: String): List<Card>
    /** The card whose name best matches [name], which may be misspelled (e.g. read by OCR). */
    suspend fun fuzzyNamed(name: String): Card? = search(name).cards.firstOrNull()
}

data class CardPage(val cards: List<Card>, val total: Int, val hasMore: Boolean)

/** Thrown when a card source is unreachable or rate limited; callers show a retry. */
open class CardSourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The card source asked us to slow down and still refused after waiting; it can be tried again after [retryAfterMillis]. */
class CardSourceRateLimitedException(val retryAfterMillis: Long) :
    CardSourceException("Rate limited by the card source; try again in ${retryAfterMillis / 1000} s")
