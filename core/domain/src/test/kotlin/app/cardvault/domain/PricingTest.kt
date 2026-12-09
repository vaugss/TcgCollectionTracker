package app.cardvault.domain

import app.cardvault.domain.model.*
import app.cardvault.domain.pricing.PriceBroker
import app.cardvault.domain.usecase.AddCardToCollection
import app.cardvault.domain.usecase.CollectionValue
import app.cardvault.domain.usecase.RefreshPrices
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
        val result = RefreshPrices(repo, listOf(broker))(c.id, "fake")
        assertEquals(RefreshPrices.Result(priced = 1, missing = 1, failed = 1), result)

        val summary = CollectionValue.of(repo.entries(c.id))
        assertEquals(listOf(Money(300, "USD")), summary.totals)
        assertEquals(4, summary.cardCount)
        assertEquals(2, summary.unpricedCount)
    }
}
