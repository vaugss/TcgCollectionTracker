package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.backup.BackupException
import app.tcgcollectiontracker.domain.backup.BackupException.Reason
import app.tcgcollectiontracker.domain.backup.BackupService
import app.tcgcollectiontracker.domain.backup.RestoreMode
import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.pricing.PricePreferences
import app.tcgcollectiontracker.domain.storage.ImageStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class BackupTest {
    private class MemoryImages : ImageStore {
        val files = mutableMapOf<String, ByteArray>()
        private var seq = 0
        override suspend fun save(bytes: ByteArray, extension: String) = "img${++seq}.$extension".also { files[it] = bytes }
        override suspend fun read(path: String) = files[path]
        override suspend fun delete(path: String) { files.remove(path) }
        override fun absolutePath(path: String) = path
    }

    private class Prefs(start: String) : PricePreferences {
        override val currency = MutableStateFlow(start)
        override suspend fun setCurrency(currency: String) { this.currency.value = currency }
    }

    private class Phone(currency: String = "EUR") {
        val repo = FakeCollectionRepository()
        val images = MemoryImages()
        val prefs = Prefs(currency)
        val backup = BackupService(repo, images, prefs, "1.2.3", clock = { Instant.parse("2026-12-10T12:00:00Z") })

        /** Everything restore should bring back, with photo contents in place of their paths. */
        suspend fun snapshot() = repo.observeCollections().first().sortedBy { it.id }.map { c ->
            c to repo.entries(c.id).sortedBy { it.owned.id }.map { e ->
                listOf(
                    e.owned.copy(frontImagePath = null, backImagePath = null),
                    e.card.toSnapshot(),
                    e.prices,
                    e.owned.frontImagePath?.let { images.files.getValue(it).toList() },
                    e.owned.backImagePath?.let { images.files.getValue(it).toList() },
                )
            }
        }
    }

    private var seq = 0
    private suspend fun Phone.add(collection: String, card: Card = testCard(), qty: Int = 1, condition: Condition = Condition.NEAR_MINT, photo: ByteArray? = null): String {
        val id = "o${++seq}"
        val front = photo?.let { images.save(it, "webp") }
        repo.addCard(OwnedCard(id, collection, card.printingId, Lang.EN, condition, Finish.NONFOIL, qty, front, null, Instant.ofEpochSecond(seq.toLong())), card)
        return id
    }

    private suspend fun Phone.backupBytes() = ByteArrayOutputStream().also { backup.backup(it) }.toByteArray()

    private suspend fun filledPhone() = Phone().apply {
        val binder = repo.createCollection("Binder", GameId.MTG)
        val trade = repo.createCollection("Trade", GameId.MTG)
        val a = add(binder.id, qty = 3, photo = byteArrayOf(1, 2, 3))
        add(binder.id, card = testCard("p2"), condition = Condition.PLAYED)
        add(trade.id, qty = 2)
        repo.savePrice(a, PriceQuote("scryfall-cardmarket", Money(250, "EUR"), true, Instant.ofEpochSecond(50), "https://example.test/a"))
        repo.savePrice(a, PriceQuote("scryfall-tcgplayer", Money(300, "USD"), false, Instant.ofEpochSecond(60)))
    }

    @Test fun `backup then restore on an empty phone gives identical data`() = runTest {
        val old = filledPhone()
        val bytes = old.backupBytes()

        val new = Phone(currency = "USD")
        val contents = new.backup.read { ByteArrayInputStream(bytes) }
        assertEquals(2, contents.collections)
        assertEquals(6, contents.cards)
        assertEquals("1.2.3", contents.manifest.appVersion)
        assertEquals(1, contents.manifest.photos)

        val result = new.backup.restore(contents, RestoreMode.REPLACE)
        assertEquals(6, result.cards)
        assertEquals(old.snapshot(), new.snapshot())
        assertEquals("EUR", new.prefs.currency.value, "replace brings back the settings")
        assertEquals(1, new.images.files.size)
    }

    @Test fun `replace removes what was on the phone and its photos`() = runTest {
        val bytes = filledPhone().backupBytes()
        val phone = Phone()
        val other = phone.repo.createCollection("Other", GameId.MTG)
        phone.add(other.id, photo = byteArrayOf(9))

        phone.backup.restore(phone.backup.read { ByteArrayInputStream(bytes) }, RestoreMode.REPLACE)

        assertEquals(listOf("Binder", "Trade"), phone.repo.observeCollections().first().map { it.name }.sorted())
        assertEquals(listOf(listOf<Byte>(1, 2, 3)), phone.images.files.values.map { it.toList() })
    }

    @Test fun `merge adds the same kind of copies together and keeps the phone's own`() = runTest {
        val old = filledPhone()
        val bytes = old.backupBytes()
        // The same collection on another phone, with its own stack of the same kind of copy.
        val phone = Phone(currency = "USD")
        val binder = old.repo.observeCollections().first().first { it.name == "Binder" }
        phone.repo.restoreCollection(binder)
        val own = phone.add(binder.id, qty = 1)

        val contents = phone.backup.read { ByteArrayInputStream(bytes) }
        phone.backup.restore(contents, RestoreMode.MERGE)

        val entries = phone.repo.entries(binder.id)
        assertEquals(4, entries.first { it.owned.id == own }.owned.quantity, "1 on the phone + 3 from the backup")
        assertNotNull(entries.first { it.owned.id == own }.owned.frontImagePath, "took the backup's photo, having none")
        assertEquals(2, phone.repo.observeCollections().first().size)
        assertEquals("USD", phone.prefs.currency.value, "merge keeps the phone's settings")

        assertEquals(1, phone.images.files.size, "no leftover photo copies")
    }

    @Test fun `merging a backup into the phone it came from changes nothing`() = runTest {
        val phone = filledPhone()
        val before = phone.snapshot()
        val bytes = phone.backupBytes()
        val result = phone.backup.restore(phone.backup.read { ByteArrayInputStream(bytes) }, RestoreMode.MERGE)
        assertEquals(0, result.cards)
        assertEquals(before, phone.snapshot())
        assertEquals(1, phone.images.files.size, "no leftover photo copies")
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun reasonFor(bytes: ByteArray): Reason =
        assertFailsWith<BackupException> { Phone().backup.read { ByteArrayInputStream(bytes) } }.reason

    @Test fun `files that aren't backups are refused with a clear reason`() = runTest {
        val good = filledPhone().backupBytes()
        val parts = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(good)).use { z -> while (true) { val e = z.nextEntry ?: break; parts[e.name] = z.readBytes() } }
        val manifest = parts.getValue("manifest.json").toString(Charsets.UTF_8)
        val data = parts.getValue("data.json").toString(Charsets.UTF_8)

        assertEquals(Reason.NOT_A_BACKUP, reasonFor("just some text".toByteArray()))
        assertEquals(Reason.NOT_A_BACKUP, reasonFor(zip("readme.txt" to "hello")))
        assertEquals(Reason.NOT_A_BACKUP, reasonFor(zip("manifest.json" to manifest.replace("tcgcollectiontracker-backup", "other-app"), "data.json" to data)))
        assertEquals(Reason.TOO_NEW, reasonFor(zip("manifest.json" to manifest.replace("\"schemaVersion\": 1", "\"schemaVersion\": 99"), "data.json" to data)))
        assertEquals(Reason.DAMAGED, reasonFor(zip("manifest.json" to manifest)))
        assertEquals(Reason.DAMAGED, reasonFor(zip("manifest.json" to manifest, "data.json" to data.take(data.length / 2))))
        assertEquals(Reason.DAMAGED, reasonFor(zip("manifest.json" to manifest, "data.json" to data)), "its photo is missing")
        assertEquals(Reason.NOT_A_BACKUP, reasonFor(good.copyOf(good.size / 3)), "cut off before the manifest ends")
    }

    @Test fun `replace runs with sync on hold and removes a restored collection's cards one by one`() = runTest {
        val old = filledPhone()
        val bytes = old.backupBytes()
        val binder = old.repo.observeCollections().first().first { it.name == "Binder" }

        // A second phone with the same Binder, holding a card the backup doesn't have.
        val fake = FakeCollectionRepository()
        val removed = mutableListOf<String>()
        val repo = object : app.tcgcollectiontracker.domain.collection.CollectionRepository by fake {
            override suspend fun removeCard(ownedId: String) { removed += ownedId; fake.removeCard(ownedId) }
        }
        fake.restoreCollection(binder)
        fake.addCard(OwnedCard("extra", binder.id, "p9", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1, null, null, Instant.EPOCH), testCard("p9"))
        var held = 0
        val service = BackupService(repo, MemoryImages(), Prefs("EUR"), "1", exclusive = { block -> held++; block() })

        service.restore(service.read { ByteArrayInputStream(bytes) }, RestoreMode.REPLACE)

        assertEquals(1, held, "the whole restore ran with sync on hold")
        assertEquals(listOf("extra"), removed, "its own deletion mark makes the cloud drop it too")
        assertNull(fake.entry("extra"))
        assertEquals(old.repo.entries(binder.id).map { it.owned.id }.sorted(), fake.entries(binder.id).map { it.owned.id }.sorted())
    }

    private fun parts(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().toString(Charsets.ISO_8859_1) } }
        return out
    }

    @Test fun `photo names that aren't ours, and texts over the limits, make a backup damaged`() = runTest {
        val p = parts(filledPhone().backupBytes())
        val manifest = p.getValue("manifest.json")
        val data = p.getValue("data.json")
        val photo = p.keys.first { it.startsWith("photos/") }
        fun with(d: String, name: String = photo) = zip("manifest.json" to manifest, "data.json" to d, name to "x")
        assertEquals(Reason.DAMAGED, reasonFor(with(data.replace(photo, "../../evil.webp"), "../../evil.webp")))
        assertEquals(Reason.DAMAGED, reasonFor(with(data.replace(photo, photo.replace(".webp", ".exe")), photo.replace(".webp", ".exe"))))
        assertEquals(Reason.DAMAGED, reasonFor(with(data.replace("\"Binder\"", "\"" + "B".repeat(61) + "\""))))
        assertEquals(Reason.DAMAGED, reasonFor(with(data.replace("\"quantity\": 3", "\"quantity\": 0"))))
    }

    @Test fun `a backup over the card limits is refused before anything changes`() = runTest {
        // 10 001 different cards in one collection.
        val big = Phone().apply {
            val c = repo.createCollection("Big", GameId.MTG)
            repeat(10_001) { add(c.id, card = testCard("b$it")) }
        }
        assertEquals(Reason.OVER_LIMIT, reasonFor(big.backupBytes()))

        // Fits on its own, but not merged into a phone whose Binder is nearly full.
        val bytes = filledPhone().backupBytes()
        val phone = Phone()
        val contents = phone.backup.read { ByteArrayInputStream(bytes) }
        val binder = contents.data.collections.first { it.name == "Binder" }
        phone.repo.restoreCollection(CardCollection(binder.id, "Binder", GameId.MTG, Instant.EPOCH))
        repeat(9_999) { phone.add(binder.id, card = testCard("big$it")) }
        val e = assertFailsWith<BackupException> { phone.backup.restore(contents, RestoreMode.MERGE) }
        assertEquals(Reason.OVER_LIMIT, e.reason)
        assertEquals(9_999, phone.repo.entriesInCollection(binder.id), "nothing was added")
        assertTrue(phone.images.files.size == 0, "no photo was copied")
        // Replacing instead fits.
        phone.backup.restore(contents, RestoreMode.REPLACE)
    }

    @Test fun `copies merged into cards already on the phone don't count as new cards`() = runTest {
        val bytes = filledPhone().backupBytes()
        val phone = Phone()
        val contents = phone.backup.read { ByteArrayInputStream(bytes) }
        phone.backup.restore(contents, RestoreMode.REPLACE)
        val binder = contents.data.collections.first { it.name == "Binder" }
        val have = phone.repo.entriesInCollection(binder.id)
        repeat(10_000 - have) { phone.add(binder.id, card = testCard("fill$it")) }
        // The same backup again, with new ids: every card joins an entry that exists.
        val again = app.tcgcollectiontracker.domain.backup.BackupContents(contents.manifest, contents.data.copy(collections = contents.data.collections.map { c ->
            c.copy(entries = c.entries.map { it.copy(id = it.id + "x") })
        }), contents.open)
        phone.backup.restore(again, RestoreMode.MERGE)
        assertEquals(10_000, phone.repo.entriesInCollection(binder.id))
    }

    @Test fun `too many zip entries are refused`() = runTest {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> repeat(BackupService.MAX_ENTRIES + 1) { z.putNextEntry(ZipEntry("f$it")); z.closeEntry() } }
        assertEquals(Reason.DAMAGED, reasonFor(out.toByteArray()))
    }
}
