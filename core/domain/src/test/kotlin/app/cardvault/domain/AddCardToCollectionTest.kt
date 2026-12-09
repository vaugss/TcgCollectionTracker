package app.cardvault.domain

import app.cardvault.domain.model.*
import app.cardvault.domain.usecase.AddCardToCollection
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class AddCardToCollectionTest {
    private val repo = FakeCollectionRepository()
    private var ids = 0
    private val add = AddCardToCollection(
        repo, Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC), { "o${++ids}" },
    )

    private fun req(collectionId: String, card: Card = testCard(), qty: Int = 1, finish: Finish = Finish.NONFOIL, front: String? = null) =
        AddCardToCollection.Request(collectionId, card, Lang.EN, Condition.NEAR_MINT, finish, qty, front)

    @Test fun `identical copies stack`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        add(req(c.id, qty = 1))
        val result = add(req(c.id, qty = 2))
        assertEquals(1, repo.owned.value.size)
        assertEquals(3, result.quantity)
    }

    @Test fun `different finish is a separate entry`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        add(req(c.id))
        add(req(c.id, finish = Finish.FOIL))
        assertEquals(2, repo.owned.value.size)
    }

    @Test fun `scanned copies are never stacked`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        add(req(c.id))
        add(req(c.id, front = "scans/a.webp"))
        assertEquals(2, repo.owned.value.size)
    }

    @Test fun `card from another game is rejected`() = runTest {
        val c = repo.createCollection("Pokemon", GameId.POKEMON)
        assertFailsWith<IllegalArgumentException> { add(req(c.id)) }
    }

    @Test fun `finish the printing lacks is rejected`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG)
        val nonfoilOnly = testCard(finishes = setOf(Finish.NONFOIL))
        assertFailsWith<IllegalArgumentException> { add(req(c.id, card = nonfoilOnly, finish = Finish.FOIL)) }
    }
}
