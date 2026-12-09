package app.cardvault.domain.pricing

import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.model.GameId
import app.cardvault.domain.model.Lang
import app.cardvault.domain.model.PriceQuote

/** A price source: Scryfall's daily TCGplayer/Cardmarket prices, an aggregator, a store... */
interface PriceBroker {
    val id: String
    val displayName: String
    val currency: String
    val supportedGames: Set<GameId>
    /** True if quotes depend on condition and language, not just the printing and finish. */
    val conditionAware: Boolean

    /** Returns null when the broker has no price for this printing and finish. */
    suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish): PriceQuote?
}
