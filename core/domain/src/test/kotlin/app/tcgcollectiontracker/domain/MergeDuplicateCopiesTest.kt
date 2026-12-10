package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.MergeDuplicateCopies
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class MergeDuplicateCopiesTest {
    private val repo = FakeCollectionRepository()
    private val deleted = mutableListOf<String>()
    private val images = object : ImageStore {
        override suspend fun save(bytes: ByteArray, extension: String): String = error("unused")
        override suspend fun read(path: String): ByteArray? = error("unused")
        override suspend fun delete(path: String) { deleted += path }
        override fun absolutePath(path: String) = path
    }
    private var seq = 0

    private suspend fun put(c: String, qty: Int, condition: Condition = Condition.NEAR_MINT, front: String? = null, card: Card = testCard()) =
        OwnedCard("o${++seq}", c, card.printingId, Lang.EN, condition, Finish.NONFOIL, qty, front, null, Instant.ofEpochSecond(seq.toLong()))
            .also { repo.addCard(it, card) }

    @Test fun `copies of the same kind become one entry with the quantities added`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG).id
        val first = put(c, 1)
        put(c, 2, front = "scans/a.webp")
        put(c, 1, front = "scans/b.webp")
        put(c, 4, condition = Condition.PLAYED)
        put(c, 5, card = testCard("p2"))

        assertEquals(2, MergeDuplicateCopies(repo, images)(c))

        val owned = repo.owned.value
        assertEquals(3, owned.size)
        val nm = owned.single { it.printingId == "p1" && it.condition == Condition.NEAR_MINT }
        assertEquals(first.id, nm.id)
        assertEquals(4, nm.quantity)
        assertEquals("scans/a.webp", nm.frontImagePath)   // it had no photo, so it takes the first one
        assertEquals(listOf("scans/b.webp"), deleted)
    }

    @Test fun `nothing to merge leaves the collection alone`() = runTest {
        val c = repo.createCollection("Main", GameId.MTG).id
        put(c, 1); put(c, 1, condition = Condition.PLAYED)
        assertEquals(0, MergeDuplicateCopies(repo, images)(c))
        assertEquals(2, repo.owned.value.size)
    }
}
