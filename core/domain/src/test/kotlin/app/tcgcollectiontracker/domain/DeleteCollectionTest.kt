package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.DeleteCollection
import java.time.Instant
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class DeleteCollectionTest {
    private class FakeImages : ImageStore {
        val stored = mutableSetOf<String>()
        override suspend fun save(bytes: ByteArray, extension: String) = "img${stored.size}.$extension".also { stored += it }
        override suspend fun read(path: String) = if (path in stored) ByteArray(0) else null
        override suspend fun delete(path: String) { stored -= path }
        override fun absolutePath(path: String) = "/files/$path"
    }

    private fun owned(id: String, collection: String, qty: Int = 1, front: String? = null, back: String? = null) =
        OwnedCard(id, collection, "p1", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, qty, front, back, Instant.EPOCH)

    @Test fun `removes the collection, its cards and their photos only`() = runTest {
        val repo = FakeCollectionRepository()
        val images = FakeImages().apply { stored += listOf("a.webp", "b.webp", "c.webp", "other.webp") }
        val gone = repo.createCollection("Binder", GameId.MTG)
        val kept = repo.createCollection("Deck", GameId.MTG)
        repo.addCard(owned("o1", gone.id, qty = 3), testCard())
        repo.addCard(owned("o2", gone.id, front = "a.webp", back = "b.webp"), testCard())
        repo.addCard(owned("o3", gone.id, front = "c.webp"), testCard())
        repo.addCard(owned("o4", kept.id, front = "other.webp"), testCard())

        val removed = DeleteCollection(repo, images)(gone.id)

        assertEquals(5, removed)
        assertEquals(listOf(kept), repo.collections.value)
        assertEquals(listOf("o4"), repo.owned.value.map { it.id })
        assertEquals(setOf("other.webp"), images.stored)
    }

    @Test fun `a photo that cannot be deleted does not stop the rest`() = runTest {
        val repo = FakeCollectionRepository()
        val c = repo.createCollection("Binder", GameId.MTG)
        repo.addCard(owned("o1", c.id, front = "a.webp", back = "b.webp"), testCard())
        val deleted = mutableListOf<String>()
        val images = object : ImageStore {
            override suspend fun save(bytes: ByteArray, extension: String) = ""
            override suspend fun read(path: String) = null
            override suspend fun delete(path: String) { if (path == "a.webp") error("locked"); deleted += path }
            override fun absolutePath(path: String) = path
        }
        DeleteCollection(repo, images)(c.id)
        assertEquals(listOf("b.webp"), deleted)
        assertTrue(repo.collections.value.isEmpty())
    }
}
