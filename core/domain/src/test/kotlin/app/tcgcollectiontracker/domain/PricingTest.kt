package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import app.tcgcollectiontracker.domain.usecase.AddCardToCollection
import app.tcgcollectiontracker.domain.usecase.CollectionValue
import app.tcgcollectiontracker.domain.usecase.RefreshPrices
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class PricingTest {
    @Test fun `money parses decimals without float drift`() {
        assertEquals(Money(1234, "USD"), Money.parse("12.34", "USD"))
        assertEquals(Money(10, "EUR"), Money.parse("0.1", "EUR"))
        assertEquals(Money(1, "EUR"), Money.parse("0.005", "EUR"))
        assertNull(Money.parse(null, "USD"))
        assertNull(Money.parse("n/a", "USD"))
    }

    @Test fun `refresh prices every card and counts gaps`() = runTest {
        val repo = FakeCollectionRepository()
        val c = repo.createCollection("Main", GameId.MTG)
        val add = AddCardToCollection(repo)
        add(AddCardToCollection.Request(c.id, testCard("p1"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 2))
        add(AddCardToCollection.Request(c.id, testCard("p2"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL))
        add(AddCardToCollection.Request(c.id, testCard("boom"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL))

        val broker = object : PriceBroker {
            override val id = "fake"; override val displayName = "Fake"; override val currency = "USD"
            override val supportedGames = setOf(GameId.MTG); override val conditionAware = false
            override suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish) = when (card.printingId) {
                "p1" -> PriceQuote("fake", Money(150, "USD"), false, Instant.EPOCH)
                "boom" -> error("network")
                else -> null
            }
        }
        val result = RefreshPrices(repo, listOf(broker))(c.id)
        assertEquals(RefreshPrices.Result(priced = 1, missing = 1, failed = 1), result)

        val summary = CollectionValue.of(repo.entries(c.id), "USD")
        assertEquals(Money(300, "USD"), summary.total)
        assertEquals(4, summary.cardCount)
        assertEquals(2, summary.unpricedCount)
    }

    private fun broker(id: String, currency: String, prices: Map<String, Long>, notMtg: Boolean = false) = object : PriceBroker {
        override val id = id; override val displayName = id; override val currency = currency
        override val supportedGames = if (notMtg) setOf(GameId.POKEMON) else setOf(GameId.MTG)
        override val conditionAware = false
        override suspend fun quote(card: Card, lang: Lang, condition: Condition, finish: Finish) =
            prices[card.printingId]?.let { PriceQuote(id, Money(it, currency), false, Instant.EPOCH) }
    }

    @Test fun `refresh asks every broker for the game and keeps each one's price`() = runTest {
        val repo = FakeCollectionRepository()
        val c = repo.createCollection("Main", GameId.MTG)
        val add = AddCardToCollection(repo)
        add(AddCardToCollection.Request(c.id, testCard("p1"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 2))
        add(AddCardToCollection.Request(c.id, testCard("p2"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL))
        add(AddCardToCollection.Request(c.id, testCard("p3"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL))
        val brokers = listOf(
            broker("tcg", "USD", mapOf("p1" to 149, "p2" to 50)),
            broker("cm", "EUR", mapOf("p1" to 120)),
            broker("other", "JPY", mapOf("p1" to 9999), notMtg = true),
        )
        assertEquals(RefreshPrices.Result(priced = 2, missing = 1, failed = 0), RefreshPrices(repo, brokers)(c.id))

        val p1 = repo.entries(c.id).first { it.card.printingId == "p1" }
        assertEquals(setOf("tcg", "cm"), p1.prices.keys)
        assertEquals(Money(149, "USD"), p1.priceIn("USD")?.price)
        assertEquals(Money(120, "EUR"), p1.priceIn("EUR")?.price)
        assertNull(p1.priceIn("JPY"))

        // Each currency is totalled on its own; a card without a euro price is unpriced in euro, not converted.
        val usd = CollectionValue.of(repo.entries(c.id), "USD")
        assertEquals(Money(348, "USD"), usd.total)
        assertEquals(1, usd.unpricedCount)
        val eur = CollectionValue.of(repo.entries(c.id), "EUR")
        assertEquals(Money(240, "EUR"), eur.total)
        assertEquals(2, eur.unpricedCount)
        assertNull(CollectionValue.of(repo.entries(c.id), "JPY").total)
    }
}
