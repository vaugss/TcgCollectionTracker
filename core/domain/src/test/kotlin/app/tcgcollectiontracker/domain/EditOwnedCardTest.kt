package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.usecase.AddCardToCollection
import app.tcgcollectiontracker.domain.usecase.EditOwnedCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class EditOwnedCardTest {
    private val repo = FakeCollectionRepository()
    private var ids = 0
    private val add = AddCardToCollection(repo, newId = { "o${++ids}" })
    private val edit = EditOwnedCard(repo)

    private suspend fun addOne(collectionId: String, card: Card = testCard(), finish: Finish = Finish.NONFOIL, qty: Int = 1) =
        add(AddCardToCollection.Request(collectionId, card, Lang.EN, Condition.NEAR_MINT, finish, qty))

    private fun req(o: OwnedCard, condition: Condition = o.condition, finish: Finish = o.finish, qty: Int = o.quantity, card: Card? = null) =
        EditOwnedCard.Request(o.id, o.language, condition, finish, qty, card)

    @Test fun `plain edit changes details and quantity`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id)
        val result = edit(req(o, condition = Condition.PLAYED, finish = Finish.FOIL, qty = 4))
        assertEquals(o.id, result.id)
        val stored = repo.owned.value.single()
        assertEquals(Condition.PLAYED, stored.condition)
        assertEquals(Finish.FOIL, stored.finish)
        assertEquals(4, stored.quantity)
    }

    @Test fun `changing the printing replaces the card and drops its price`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id)
        repo.savePrice(o.id, PriceQuote("b", Money(100, "USD"), false, java.time.Instant.EPOCH, null))
        val other = testCard(id = "p2")
        edit(req(o, card = other))
        assertEquals("p2", repo.owned.value.single().printingId)
        assertEquals("p2", repo.entry(o.id)!!.card.printingId)
        assertNull(repo.prices[o.id])
    }

    @Test fun `edit that matches another stack merges them`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val nm = addOne(c.id, qty = 2)
        val played = add(AddCardToCollection.Request(c.id, testCard(), Lang.EN, Condition.PLAYED, Finish.NONFOIL, 3))
        val result = edit(req(played, condition = Condition.NEAR_MINT))
        assertEquals(nm.id, result.id)
        assertEquals(5, repo.owned.value.single().quantity)
    }

    @Test fun `new printing without the old finish falls back to its first finish`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id, finish = Finish.FOIL)
        val foilOnly = testCard(id = "p2", finishes = setOf(Finish.ETCHED, Finish.NONFOIL))
        edit(req(o, card = foilOnly))
        assertEquals(Finish.NONFOIL, repo.owned.value.single().finish)
    }

    @Test fun `finish the current printing lacks is rejected`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id)
        assertFailsWith<IllegalArgumentException> { edit(req(o, finish = Finish.ETCHED)) }
    }

    @Test fun `quantity below one is rejected`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id)
        assertFailsWith<IllegalArgumentException> { edit(req(o, qty = 0)) }
    }

    @Test fun `printing from another game is rejected`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val o = addOne(c.id)
        assertFailsWith<IllegalArgumentException> { edit(req(o, card = testCard(id = "pk", game = GameId.POKEMON))) }
    }
}
