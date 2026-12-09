package app.cardvault.game.mtg

import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.model.GameId
import app.cardvault.domain.model.Lang
import app.cardvault.domain.model.Money
import app.cardvault.domain.model.PriceQuote
import app.cardvault.domain.pricing.PriceBroker
import java.time.Clock
import java.time.Instant

/**
 * Scryfall's once-a-day prices: TCGplayer market price in USD, Cardmarket trend in EUR.
 * They are near-mint prices per finish, so condition and language don't change the quote.
 */
class ScryfallPriceBroker(
    private val client: ScryfallClient,
    private val market: Market,
    private val clock: Clock = Clock.systemUTC(),
) : PriceBroker {
    enum class Market(val brokerId: String, val label: String, val currency: String, val purchaseKey: String) {
        TCGPLAYER_USD("scryfall-tcgplayer", "TCGplayer (via Scryfall)", "USD", "tcgplayer"),
        CARDMARKET_EUR("scryfall-cardmarket", "Cardmarket (via Scryfall)", "EUR", "cardmarket"),
    }

    override val id = market.brokerId
    override val displayName = market.label
    override val currency = market.currency
    override val supportedGames = setOf(GameId.MTG)
    override val conditionAware = false

    override suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish): PriceQuote? {
        require(card.game == GameId.MTG) { "Scryfall only prices Magic cards" }
        val sc = client.card(card.printingId) ?: return null
        val p = sc.prices
        val raw = when (market) {
            Market.TCGPLAYER_USD -> when (finish) {
                Finish.NONFOIL -> p.usd
                Finish.FOIL -> p.usdFoil
                Finish.ETCHED -> p.usdEtched
            }
            Market.CARDMARKET_EUR -> when (finish) {
                Finish.NONFOIL -> p.eur
                Finish.FOIL, Finish.ETCHED -> p.eurFoil
            }
        }
        val money = Money.parse(raw, currency) ?: return null
        return PriceQuote(
            brokerId = id,
            price = money,
            conditionSpecific = false,
            fetchedAt = Instant.now(clock),
            url = sc.purchaseUris?.get(market.purchaseKey),
        )
    }
}
