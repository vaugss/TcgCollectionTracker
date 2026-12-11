package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.sync.*
import kotlin.test.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

/** The local database's sync side, in memory. */
class FakeSyncStore : SyncStore {
    data class Row<T>(val value: T, val owner: String?, val dirty: Boolean, val photos: List<String> = emptyList(), val keptLocal: Boolean = false)

    val collections = mutableMapOf<String, Row<SyncCollection>>()
    val entries = mutableMapOf<String, Row<SyncEntry>>()
    val tombstones = mutableMapOf<String, Tombstone>()
    private val changes = MutableStateFlow(0)

    override suspend fun <T> transaction(block: suspend () -> T) = block()
    override suspend fun collectionUpdatedAt(id: String) = collections[id]?.value?.updatedAt
    override suspend fun entryUpdatedAt(id: String) = entries[id]?.value?.updatedAt
    override suspend fun tombstoneAt(id: String) = tombstones[id]?.deletedAt

    override suspend fun saveRemoteCollection(uid: String, collection: SyncCollection) {
        collections[collection.id] = Row(collection, uid, dirty = false)
    }
    override suspend fun saveRemoteEntry(entry: SyncEntry) {
        entries[entry.id] = Row(entry, null, dirty = false, photos = entries[entry.id]?.photos.orEmpty())
    }
    override suspend fun deleteCollection(id: String): List<String> {
        collections.remove(id)
        val gone = entries.values.filter { it.value.collectionId == id }
        gone.forEach { entries.remove(it.value.id) }
        return gone.flatMap { it.photos }
    }
    override suspend fun deleteEntry(id: String) = entries.remove(id)?.photos.orEmpty()
    override suspend fun clearTombstone(id: String) { tombstones.remove(id) }

    private fun owned(uid: String) = collections.filterValues { it.owner == uid }.keys
    override suspend fun pending(uid: String): PendingChanges {
        val mine = owned(uid)
        return PendingChanges(
            collections.values.filter { it.owner == uid && it.dirty }.map { it.value },
            entries.values.filter { it.value.collectionId in mine && it.dirty }.map { it.value },
            tombstones.values.toList(),
        )
    }
    override fun observePendingCount(uid: String): Flow<Int> = changes.map { 0 }
    override suspend fun markPushed(pushed: PendingChanges) {
        pushed.collections.forEach { c -> collections[c.id]?.takeIf { it.value == c }?.let { collections[c.id] = it.copy(dirty = false) } }
        pushed.entries.forEach { e -> entries[e.id]?.takeIf { it.value == e }?.let { entries[e.id] = it.copy(dirty = false) } }
        pushed.deletions.forEach { tombstones.remove(it.id) }
    }
    override fun observeUnclaimedCount() = flowOf(collections.values.count { it.owner == null && !it.keptLocal })
    override suspend fun claimUnclaimed(uid: String) {
        collections.replaceAll { _, r -> if (r.owner == null && !r.keptLocal) r.copy(owner = uid) else r }
    }
    override suspend fun keepUnclaimedLocal() {
        collections.replaceAll { _, r -> if (r.owner == null) r.copy(keptLocal = true) else r }
    }

    override suspend fun releaseAccount(uid: String) {
        collections.replaceAll { _, r -> if (r.owner == uid) r.copy(owner = null, dirty = true) else r }
        tombstones.clear()
    }

    fun localCollection(c: SyncCollection, owner: String? = "u1") { collections[c.id] = Row(c, owner, dirty = true) }
    fun localEntry(e: SyncEntry, photos: List<String> = emptyList()) { entries[e.id] = Row(e, null, dirty = true, photos) }
}

class FakeSyncBackend : SyncBackend {
    val pushed = mutableListOf<PendingChanges>()
    var cloud = RemoteSnapshot()
    var offline = false
    override suspend fun push(uid: String, changes: PendingChanges) {
        if (offline) error("offline")
        pushed += changes
    }
    override suspend fun fetch(uid: String): RemoteSnapshot {
        if (offline) error("offline")
        return cloud
    }
    override fun observe(uid: String) = flowOf(cloud)
}

class RecordingImages : ImageStore {
    val deleted = mutableListOf<String>()
    override suspend fun save(bytes: ByteArray, extension: String) = "x.$extension"
    override suspend fun read(path: String): ByteArray? = null
    override suspend fun delete(path: String) { deleted += path }
    override fun absolutePath(path: String) = path
}

class SyncEngineTest {
    private val store = FakeSyncStore()
    private val backend = FakeSyncBackend()
    private val images = RecordingImages()
    private val touched = mutableListOf<Set<String>>()
    private val engine = SyncEngine(store, backend, flowOf("u1"), images, afterRemoteChange = { touched += it }, clock = { 1000 })

    private fun collection(id: String = "c1", name: String = "Binder", at: Long = 1, deleted: Boolean = false) =
        SyncCollection(id, name, "MTG", createdAt = 0, updatedAt = at, deleted = deleted)

    private fun entry(id: String = "e1", collection: String = "c1", qty: Int = 1, at: Long = 1, deleted: Boolean = false) =
        SyncEntry(id, collection, "p1", "EN", "NEAR_MINT", "NONFOIL", qty, addedAt = 0, updatedAt = at,
            cardJson = CARD_JSON, cardName = "Sol Ring", deleted = deleted)

    @Test fun `remote collections and entries arrive, collections first`() = runTest {
        // The entry is listed before its collection could have been stored: it must still land.
        val changed = engine.applyRemote("u1", RemoteSnapshot(listOf(collection()), listOf(entry(qty = 3))))
        assertEquals(setOf("c1"), changed)
        assertEquals("u1", store.collections["c1"]?.owner)
        assertFalse(store.collections.getValue("c1").dirty, "what came from the cloud isn't pushed back")
        assertEquals(3, store.entries["e1"]?.value?.quantity)
        assertEquals(listOf(setOf("c1")), touched)
    }

    @Test fun `entries of a collection this phone doesn't have are skipped`() = runTest {
        engine.applyRemote("u1", RemoteSnapshot(entries = listOf(entry(collection = "gone"))))
        assertTrue(store.entries.isEmpty())
    }

    @Test fun `the newer side wins per entry`() = runTest {
        store.localCollection(collection())
        store.localEntry(entry("e1", qty = 2, at = 10))
        store.localEntry(entry("e2", qty = 2, at = 10))
        engine.applyRemote("u1", RemoteSnapshot(entries = listOf(entry("e1", qty = 5, at = 20), entry("e2", qty = 9, at = 5))))
        assertEquals(5, store.entries.getValue("e1").value.quantity)
        assertEquals(2, store.entries.getValue("e2").value.quantity)
        assertTrue(store.entries.getValue("e2").dirty, "the newer local edit still goes up")
    }

    @Test fun `a remote edit keeps this phone's scan photos`() = runTest {
        store.localCollection(collection())
        store.localEntry(entry(at = 1), photos = listOf("scan.webp"))
        engine.applyRemote("u1", RemoteSnapshot(entries = listOf(entry(qty = 4, at = 2))))
        assertEquals(listOf("scan.webp"), store.entries.getValue("e1").photos)
    }

    @Test fun `remote deletions remove the record here and its photos`() = runTest {
        store.localCollection(collection(at = 1))
        store.localEntry(entry("e1", at = 1), photos = listOf("a.webp"))
        store.localCollection(collection("c2", at = 1))
        store.localEntry(entry("e2", collection = "c2", at = 1), photos = listOf("b.webp"))
        engine.applyRemote("u1", RemoteSnapshot(
            collections = listOf(collection("c2", at = 3, deleted = true)),
            entries = listOf(entry("e1", at = 2, deleted = true)),
        ))
        assertNull(store.entries["e1"])
        assertNull(store.collections["c2"])
        assertNull(store.entries["e2"], "a deleted collection takes its entries")
        assertEquals(setOf("a.webp", "b.webp"), images.deleted.toSet())
    }

    @Test fun `a local delete newer than the remote edit isn't undone, and is pushed`() = runTest {
        store.tombstones["e1"] = Tombstone("e1", Tombstone.Kind.ENTRY, "c1", deletedAt = 50)
        store.localCollection(collection())
        engine.applyRemote("u1", RemoteSnapshot(entries = listOf(entry("e1", at = 40))))
        assertNull(store.entries["e1"])
        assertTrue(engine.syncNow().not(), "not signed in through start(): nothing to do")
        engine.push("u1")
        assertEquals(listOf("e1"), backend.pushed.single().deletions.map { it.id })
        assertTrue(store.tombstones.isEmpty())
    }

    @Test fun `a remote edit newer than the local delete restores the record and drops the tombstone`() = runTest {
        store.localCollection(collection())
        store.tombstones["e1"] = Tombstone("e1", Tombstone.Kind.ENTRY, "c1", deletedAt = 50)
        engine.applyRemote("u1", RemoteSnapshot(entries = listOf(entry("e1", at = 60))))
        assertNotNull(store.entries["e1"])
        assertTrue(store.tombstones.isEmpty())
    }

    @Test fun `push sends only the account's dirty records and marks them sent`() = runTest {
        store.localCollection(collection("c1"))
        store.localEntry(entry("e1"))
        store.localCollection(collection("c2"), owner = null)  // on this phone only
        store.localEntry(entry("e2", collection = "c2"))
        engine.push("u1")
        val sent = backend.pushed.single()
        assertEquals(listOf("c1"), sent.collections.map { it.id })
        assertEquals(listOf("e1"), sent.entries.map { it.id })
        assertTrue(store.pending("u1").isEmpty)
        engine.push("u1")
        assertEquals(1, backend.pushed.size, "nothing new to send")
    }

    @Test fun `a failed push keeps the changes for later`() = runTest {
        store.localCollection(collection())
        backend.offline = true
        assertFails { engine.push("u1") }
        assertEquals(1, store.pending("u1").size)
    }

    @Test fun `local collections are uploaded only when the user says so`() = runTest {
        store.localCollection(collection("c1"), owner = null)
        store.localCollection(collection("c2"), owner = null)
        store.claimUnclaimed("u1")
        assertEquals(setOf("c1", "c2"), store.pending("u1").collections.map { it.id }.toSet())

        store.localCollection(collection("c3"), owner = null)
        store.keepUnclaimedLocal()
        store.claimUnclaimed("u1")
        assertNull(store.collections.getValue("c3").owner, "kept local stays local")
    }

    @Test fun `while sync is paused nothing is pushed and no remote change lands`() = runTest {
        store.collections["c1"] = FakeSyncStore.Row(collection(), "u1", dirty = true)
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val paused = launch { engine.pauseWhile { release.await() } }
        testScheduler.runCurrent()
        val pushing = launch { engine.push("u1") }
        val applying = launch { engine.applyRemote("u1", RemoteSnapshot(listOf(collection("c2")))) }
        testScheduler.runCurrent()
        assertTrue(backend.pushed.isEmpty(), "held back while paused")
        assertNull(store.collections["c2"], "held back while paused")

        release.complete(Unit)
        paused.join(); pushing.join(); applying.join()
        assertEquals(1, backend.pushed.size)
        assertNotNull(store.collections["c2"])
    }
}

private val CARD_JSON = kotlinx.serialization.json.Json.encodeToString(app.tcgcollectiontracker.domain.model.CardSnapshot.serializer(), testCard())
