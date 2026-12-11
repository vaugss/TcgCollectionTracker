package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.AccountValidation
import app.tcgcollectiontracker.domain.account.FieldProblem
import app.tcgcollectiontracker.domain.export.CsvExporter
import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.domain.limits.LimitExceededException.Limit
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.limits.StoredData
import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.net.UrlPath
import app.tcgcollectiontracker.domain.sync.SyncCollection
import app.tcgcollectiontracker.domain.sync.SyncEntry
import app.tcgcollectiontracker.domain.usecase.AddCardToCollection
import app.tcgcollectiontracker.domain.usecase.EditOwnedCard
import java.time.Instant
import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class SecurityLimitsTest {
    @Test fun `search text is cleaned and cut at 100 characters`() {
        assertEquals("Sol Ring", TextInput.clean("  Sol\u0000 ​Ring‮ \n", Limits.SEARCH))
        assertEquals("Lim-Dûl", TextInput.clean("Lim-Dûl", Limits.SEARCH), "NFC")
        assertEquals(100, TextInput.clean("a".repeat(150), Limits.SEARCH).length)
        // A surrogate pair at the cut is dropped whole, never split.
        val emoji = "a".repeat(99) + "😀"
        assertEquals("a".repeat(99), TextInput.clean(emoji, Limits.SEARCH))
        assertEquals("", TextInput.clean("‪‫⁦", Limits.SEARCH))
        assertEquals("Sol ", TextInput.typing("Sol ", Limits.SEARCH), "a space can still be typed")
    }

    @Test fun `passwords are 8 to 32 characters`() {
        assertNull(AccountValidation.newPassword("abc12345" + "x".repeat(24)))
        assertEquals(FieldProblem.PASSWORD_TOO_LONG, AccountValidation.newPassword("abc12345" + "x".repeat(25)))
        assertEquals(FieldProblem.PASSWORD_TOO_SHORT, AccountValidation.newPassword("abc1234"))
        assertEquals(mapOf(AccountField.PASSWORD to FieldProblem.PASSWORD_TOO_LONG), AccountValidation.signIn("a@b.co", "x".repeat(33)))
        assertEquals(FieldProblem.TOO_LONG, AccountValidation.personName("n".repeat(51)))
        assertEquals(FieldProblem.TOO_LONG, AccountValidation.email("a".repeat(250) + "@b.co"))
    }

    private suspend fun FakeCollectionRepository.stack(collection: String, qty: Int, id: String) =
        addCard(OwnedCard(id, collection, "p$id", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, qty, null, null, Instant.EPOCH), testCard("p$id"))

    @Test fun `a collection holds up to 10 000 different cards, copies of one count once`() = runTest {
        val repo = FakeCollectionRepository()
        val discarded = mutableListOf<String>()
        val add = AddCardToCollection(repo, discardImage = { discarded += it })
        val c = repo.createCollection("Binder", GameId.MTG)
        repeat(9_999) { repo.stack(c.id, 1, "a$it") }
        add(AddCardToCollection.Request(c.id, testCard("p1"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1))
        val e = assertFailsWith<LimitExceededException> {
            add(AddCardToCollection.Request(c.id, testCard("p2"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1, frontImagePath = "scan.webp"))
        }
        assertEquals(Limit.COLLECTION_ENTRIES, e.limit)
        assertEquals(listOf("scan.webp"), discarded, "the photo of a card that didn't fit is deleted")
        // More copies of a card already there: no new entry, no limit.
        add(AddCardToCollection.Request(c.id, testCard("p1"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 50_000))
        assertEquals(10_000, repo.entriesInCollection(c.id))
        assertEquals(60_000L, repo.copiesIn(c.id))
    }

    @Test fun `a card game holds up to 200 000 different cards across its collections`() = runTest {
        val repo = FakeCollectionRepository()
        val add = AddCardToCollection(repo)
        val c = repo.createCollection("Binder", GameId.MTG)
        repo.otherEntries[GameId.MTG] = 199_999
        add(AddCardToCollection.Request(c.id, testCard("x1"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1))
        val e = assertFailsWith<LimitExceededException> {
            add(AddCardToCollection.Request(c.id, testCard("x2"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1))
        }
        assertEquals(Limit.GAME_ENTRIES, e.limit)
        // Another game is not affected.
        val poke = repo.createCollection("Poke", GameId.POKEMON)
        add(AddCardToCollection.Request(poke.id, testCard("y", GameId.POKEMON), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 500))
    }

    @Test fun `copies of one card have no limit beyond what the number can hold`() = runTest {
        val repo = FakeCollectionRepository()
        val c = repo.createCollection("Binder", GameId.MTG)
        repo.stack(c.id, 9_000, "a")
        val edit = EditOwnedCard(repo)
        edit(EditOwnedCard.Request("a", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 25_000))
        assertEquals(25_000L, repo.copiesIn(c.id))
        edit(EditOwnedCard.Request("a", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, Int.MAX_VALUE - 1))
        val e = assertFailsWith<LimitExceededException> {
            AddCardToCollection(repo)(AddCardToCollection.Request(c.id, testCard("pa"), Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 2))
        }
        assertEquals(Limit.QUANTITY, e.limit)
        assertEquals(1L, e.room)
    }

    @Test fun `dashboard totals don't overflow`() {
        val many = (1..3).map { i ->
            CollectionEntry(OwnedCard("o$i", "c", "p$i", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, Int.MAX_VALUE, null, null, Instant.EPOCH), testCard("p$i"), emptyMap())
        }
        val stats = app.tcgcollectiontracker.domain.usecase.CollectionStats.of(many, "EUR", app.tcgcollectiontracker.domain.game.GameTraits.NONE)
        assertEquals(3L * Int.MAX_VALUE, stats.copies)
        assertEquals(3L * Int.MAX_VALUE, stats.byRarity.sumOf { it.copies })
    }

    @Test fun `values in a URL path are one encoded segment`() {
        assertEquals("cards/mh2/123%E2%98%85", UrlPath.of("cards", "mh2", "123★"))
        assertEquals("cards/..%2F..%2Fadmin", UrlPath.of("cards", "../../admin"))
        assertEquals("cards/a%3Fb%23c%20d", UrlPath.of("cards", "a?b#c d"))
        assertNull(UrlPath.of("cards", ".."))
        assertNull(UrlPath.of("cards", "  "))
    }

    @Test fun `spreadsheet formulas in text cells are defused`() {
        assertEquals("'=HYPERLINK(\"x\")", CsvExporter.safeText("=HYPERLINK(\"x\")"))
        assertEquals("'+1", CsvExporter.safeText("+1"))
        assertEquals("'@SUM(A1)", CsvExporter.safeText("@SUM(A1)"))
        assertEquals("Sol Ring", CsvExporter.safeText("Sol Ring"))
    }

    @Test fun `cloud records this app couldn't have written are refused`() {
        val card = Json.encodeToString(CardSnapshot.serializer(), testCard())
        fun entry(id: String = "e1", qty: Int = 1, json: String = card, finish: String = "NONFOIL") =
            SyncEntry(id, "c1", "p1", "EN", "NEAR_MINT", finish, qty, 0, 0, json, "Sol Ring")
        assertTrue(StoredData.isValid(entry()))
        assertFalse(StoredData.isValid(entry(id = "../x")))
        assertFalse(StoredData.isValid(entry(qty = 0)))
        assertFalse(StoredData.isValid(entry(finish = "SHINY")))
        assertFalse(StoredData.isValid(entry(json = "{not json")))
        val badImage = Json.encodeToString(CardSnapshot.serializer(), testCard().copy(images = CardImages(small = "http://example.test/a.jpg")))
        assertFalse(StoredData.isValid(entry(json = badImage)), "images must be https")
        assertTrue(StoredData.isValid(entry(id = "e2", qty = 0, json = "").copy(deleted = true)))
        assertTrue(StoredData.isValid(SyncCollection("c1", "Binder", "MTG", 0, 0)))
        assertFalse(StoredData.isValid(SyncCollection("c1", "x".repeat(61), "MTG", 0, 0)))
        assertFalse(StoredData.isValid(SyncCollection("c1", "Binder", "YUGIOH", 0, 0)))
    }

    @Test fun `set codes and numbers read by the scanner must look printed`() {
        val read = app.tcgcollectiontracker.domain.game.CardRecognizerHints.InfoLine("../sets", "12?x=1", "en")
        val kept = app.tcgcollectiontracker.domain.scan.CardRecognizer.plausible(read)
        assertNull(kept.setCode)
        assertNull(kept.collectorNumber)
        assertEquals("en", kept.langCode)
        val ok = app.tcgcollectiontracker.domain.scan.CardRecognizer.plausible(
            app.tcgcollectiontracker.domain.game.CardRecognizerHints.InfoLine("NEO", "226★", null))
        assertEquals("NEO", ok.setCode)
        assertEquals("226★", ok.collectorNumber)
    }
}

