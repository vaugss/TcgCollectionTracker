package app.tcgcollectiontracker.game.fab

import app.tcgcollectiontracker.domain.card.CardSourceException
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest

class FabTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun source(dir: File, down: Boolean = false): Pair<FabCardDataSource, MutableList<String>> {
        val seen = mutableListOf<String>()
        val engine = MockEngine { req ->
            seen += req.url.toString()
            val name = req.url.encodedPath.substringAfterLast('/')
            if (down) respond("", HttpStatusCode.ServiceUnavailable)
            else respond(fixture(name), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/plain"))
        }
        return FabCardDataSource(HttpClient(engine), "Test/1.0", dir, Dispatchers.Unconfined) to seen
    }

    private fun tempDir() = Files.createTempDirectory("fab").toFile().apply { deleteOnExit() }

    @Test fun `downloads the pinned list once and keeps it`() = runTest {
        val dir = tempDir()
        val (src, seen) = source(dir)
        src.search("strike")
        assertEquals(
            listOf("card.json", "set.json").map { "https://raw.githubusercontent.com/the-fab-cube/flesh-and-blood-cards/${FabDataset.TAG}/json/english/$it" },
            seen,
        )
        assertTrue(File(dir, "fab-${FabDataset.TAG}.json").isFile)
        // Another start of the app reads the kept file.
        val (again, seenAgain) = source(dir, down = true)
        assertEquals(5, again.search("enlightened").cards.size)
        assertEquals(emptyList(), seenAgain)
    }

    @Test fun `a failed download is a card source error`() = runTest {
        assertFailsWith<CardSourceException> { source(tempDir(), down = true).first.search("snatch") }
    }

    @Test fun `groups foilings into one printing per code, edition and art`() = runTest {
        val src = source(tempDir()).first
        val alpha = src.byId("WTR159-A")!!
        assertEquals(GameId.FAB, alpha.game)
        assertEquals("Enlightened Strike (Red)", alpha.name)
        assertEquals("WTR", alpha.setCode)
        assertEquals("Welcome to Rathe", alpha.setName)
        assertEquals("159", alpha.collectorNumber)
        assertEquals("Majestic", alpha.rarity)
        assertEquals(setOf(Finish.NONFOIL, Finish.FOIL), alpha.finishes)
        assertEquals(AttrValue.Text("Alpha"), alpha.attributes[FabAttributes.PRINT_RUN])
        assertEquals(AttrValue.Text("2019-10-11"), alpha.attributes[FabAttributes.RELEASED])
        assertEquals(AttrValue.Number(1.0), alpha.attributes[FabAttributes.PITCH])
        assertEquals(AttrValue.Number(5.0), alpha.attributes[FabAttributes.POWER])
        assertTrue((alpha.attributes[FabAttributes.TEXT] as AttrValue.Text).value.contains("+2{p}"))
        assertNotNull(src.byId("WTR159-U"))
        val cold = src.byId("ANQ000-N-AA-FA")!!
        assertEquals(setOf(Finish.COLD_FOIL), cold.finishes)
        assertEquals(AttrValue.Text("Alternate Art · Full Art"), cold.attributes[FabAttributes.PRINT_RUN])
    }

    @Test fun `a double-faced card shows its back, and a back alone is not listed`() = runTest {
        val src = source(tempDir()).first
        val drop = src.byId("ENG025-N")!!
        assertEquals("A Drop in the Ocean (Blue)", drop.name)
        assertNotNull(drop.images.backNormal)
        assertTrue(drop.images.backNormal != drop.images.normal)
        // Inner Chi is the back of many cards, listed only where it was printed on its own.
        assertEquals(setOf("SEN"), src.search("inner chi").cards.map { it.setCode }.toSet())
    }

    @Test fun `search by every word, the three pitches by color`() = runTest {
        val src = source(tempDir()).first
        assertEquals(setOf("Snatch (Red)", "Snatch (Yellow)", "Snatch (Blue)"), src.search("snatch").cards.map { it.name }.toSet())
        assertEquals(listOf("Snatch (Yellow)"), src.search("SNATCH yellow").cards.map { it.name }.distinct())
        assertEquals(0, src.search("snatch green").total)
        val strike = src.search("enlightened strike").cards
        assertEquals("ANQ", strike.first().setCode, "newest first")
        assertEquals(strike.size, src.printingsOf("Enlightened Strike (Red)").size)
    }

    @Test fun `the name read on a card finds it whatever its pitch`() = runTest {
        val src = source(tempDir()).first
        assertTrue(src.fuzzyNamed("Snatch")!!.name.startsWith("Snatch ("))
        assertEquals("Enlightened Strike (Red)", src.fuzzyNamed("Enlightened Strike")!!.name)
    }

    @Test fun `finds the printing by its code, the plain one first`() = runTest {
        val src = source(tempDir()).first
        assertEquals("MST095-N", src.byPrinting("MST", "95")!!.printingId)
        assertEquals("WTR159-U", src.byPrinting("wtr", "159")!!.printingId)
        assertNull(src.byPrinting("WTR", "999"))
    }

    @Test fun `images from hosts that went away come from Legend Story's bucket`() {
        assertEquals(
            "https://legendstory-production-s3-public.s3.amazonaws.com/media/cards/large/ASR013.webp",
            FabMapper.imageUrl("https://d2wlb52bya4y8z.cloudfront.net/media/cards/large/ASR013.webp"),
        )
        assertEquals(
            "https://legendstory-production-s3-public.s3.amazonaws.com/media/cards/large/EVR020-CF.webp",
            FabMapper.imageUrl("https://dhhim4ltzu1pj.cloudfront.net/media/images/EVR020-CF.width-450.png"),
        )
        val kept = "https://storage.googleapis.com/fabmaster/cardfaces/2024-MST/EN/MST112.png"
        assertEquals(kept, FabMapper.imageUrl(kept))
    }

    @Test fun `reads the code on the card`() {
        val h = FabRecognizerHints
        val wtr = h.parseInfoLine("M WTR159 © LSS 2019")!!
        assertEquals("WTR", wtr.setCode); assertEquals("159", wtr.collectorNumber)
        assertEquals("1HP", h.parseInfoLine("1HP361")!!.setCode)
        assertEquals("095", h.parseInfoLine("MST O95")!!.collectorNumber)
        assertNull(h.parseInfoLine("© LSS 2024"))
    }

    @Test fun `sorts and charts by pitch, class and cost`() = runTest {
        val src = source(tempDir()).first
        val snatch = src.search("snatch").cards
        assertEquals(setOf("red", "yellow", "blue"), snatch.mapNotNull { FabTraits.colorGroup(it) }.toSet())
        assertEquals(setOf("generic"), snatch.mapNotNull { FabTraits.heroClass(it) }.toSet())
        assertEquals(0.0, FabTraits.cost(snatch.first()))
        assert(FabTraits.rarityRank("Fabled") > FabTraits.rarityRank("Majestic"))
    }
}
