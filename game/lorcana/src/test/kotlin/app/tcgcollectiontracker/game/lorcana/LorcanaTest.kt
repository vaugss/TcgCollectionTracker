package app.tcgcollectiontracker.game.lorcana

import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.game.common.PacedHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class LorcanaTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun source(handler: (path: String, query: String) -> Pair<HttpStatusCode, String>): Pair<LorcastCardDataSource, MutableList<String>> {
        val seen = mutableListOf<String>()
        val engine = MockEngine { req ->
            seen += req.url.encodedPath + "?" + req.url.encodedQuery
            val (status, body) = handler(req.url.encodedPath, req.url.parameters["q"] ?: "")
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val http = PacedHttpClient(HttpClient(engine), Lorcast.BASE_URL, "Test/1.0", "Lorcast", PacedHttpClient.Pacing.NONE)
        return LorcastCardDataSource(http) to seen
    }

    @Test fun `values from a scan or a backup stay one path segment`() = runTest {
        val (src, seen) = source { _, _ -> HttpStatusCode.NotFound to "{}" }
        src.byId("../../admin?x=1")
        src.byPrinting("1/../2", "7#a")
        assertEquals(listOf("/v0/cards/..%2F..%2Fadmin%3Fx%3D1?", "/v0/cards/1%2F..%2F2/7%23a?"), seen)
        assertNull(src.byId(".."))
        assertEquals(2, seen.size, "nothing sent for an unusable id")
    }

    @Test fun `search text is cut at 100 characters`() = runTest {
        val (src, seen) = source { _, _ -> HttpStatusCode.OK to """{"results":[]}""" }
        src.search("elsa".repeat(40) + "\u0000")
        val q = java.net.URLDecoder.decode(seen.single().substringAfter("q=").substringBefore("&"), "UTF-8")
        assertEquals(100, q.length)
    }

    @Test fun `maps a Lorcast card with its name and version, stats and symbols`() = runTest {
        val (src, seen) = source { _, _ -> HttpStatusCode.OK to fixture("elsa.json") }
        val card = src.byPrinting("1", "0207")!!
        assertEquals("/v0/cards/1/207?", seen.single())
        assertEquals(GameId.LORCANA, card.game)
        assertEquals("Elsa - Spirit of Winter", card.name)
        assertEquals("1", card.setCode)
        assertEquals("The First Chapter", card.setName)
        assertEquals("207", card.collectorNumber)
        assertEquals("Enchanted", card.rarity)
        assertEquals(Lang.EN, card.lang)
        assertEquals(setOf(Finish.FOIL), card.finishes, "Enchanted cards are only printed foil")
        assertEquals(AttrValue.TextList(listOf("Amethyst")), card.attributes[LorcanaAttributes.INK])
        assertEquals(AttrValue.Number(8.0), card.attributes[LorcanaAttributes.COST])
        assertEquals(AttrValue.Number(3.0), card.attributes[LorcanaAttributes.LORE])
        assertEquals(AttrValue.TextList(listOf("Floodborn", "Hero", "Queen", "Sorcerer")), card.attributes[LorcanaAttributes.CLASSIFICATIONS])
        val text = (card.attributes[LorcanaAttributes.TEXT] as AttrValue.Text).value
        assert("pay 6 {I}" in text) { text }
        assert(card.images.normal!!.startsWith("https://cards.lorcast.io/"))
    }

    @Test fun `search lists every printing, newest first, with dual inks`() = runTest {
        val (src, seen) = source { _, _ -> HttpStatusCode.OK to fixture("search_stitch.json") }
        val page = src.search("stitch")
        assert(seen.single().startsWith("/v0/cards/search?q=stitch&unique=prints")) { seen }
        assertEquals(3, page.cards.size)
        assertEquals(false, page.hasMore)
        val dual = page.cards.first { it.collectorNumber == "31" }
        assertEquals("Lilo & Stitch - Fun-Loving Friends", dual.name)
        assertEquals(AttrValue.TextList(listOf("Amber", "Steel")), dual.attributes[LorcanaAttributes.INK])
        assertEquals("Super rare", dual.rarity)
        assertEquals(setOf(Finish.NONFOIL, Finish.FOIL), dual.finishes)
        assertEquals(emptyList(), src.search("stitch", page = 2).cards, "Lorcast doesn't page")
    }

    @Test fun `printings of a card search its name and version`() = runTest {
        val queries = mutableListOf<String>()
        val (src, _) = source { _, q -> queries += q; HttpStatusCode.OK to """{"results":[]}""" }
        src.printingsOf("Stitch - \"Rock Star\"")
        assertEquals("n:\"Stitch\" v:\"Rock Star\"", queries.single())
    }

    @Test fun `prices come per finish in USD`() = runTest {
        val (src, _) = source { _, _ -> HttpStatusCode.OK to fixture("elsa.json") }
        val broker = LorcastPriceBroker(src)
        val card = src.byId("crd_cbc18e77d7ec4d50bf19650a9a559686")!!
        assertNull(broker.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL))
        val foil = broker.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.FOIL)!!
        assertEquals("USD", foil.price.currency)
        assert(foil.price.amountMinor > 0)
    }

    @Test fun `reads the info line printed bottom left`() {
        val h = LorcanaRecognizerHints
        val read = h.parseInfoLine("9/204 • EN • 9")!!
        assertEquals("9", read.setCode); assertEquals("9", read.collectorNumber); assertEquals("en", read.langCode)
        val ocr = h.parseInfoLine("2O7/2O4 · EN · 1")!!
        assertEquals("1", ocr.setCode); assertEquals("207", ocr.collectorNumber); assertEquals("en", ocr.langCode)
        // As OCR read a real card: dashes and a dot for the bullets, the artist in front.
        val dashes = h.parseInfoLine(">Matthew Robert Davies 207/204 - EN.1")!!
        assertEquals("207", dashes.collectorNumber); assertEquals("en", dashes.langCode); assertEquals("1", dashes.setCode)
        assertEquals("12", h.parseInfoLine("Aisha D. 12/204")!!.collectorNumber)
        assertNull(h.parseInfoLine("Disney Lorcana"))
    }

    @Test fun `sorts and charts by ink, cost, rarity and type`() = runTest {
        val (src, _) = source { _, _ -> HttpStatusCode.OK to fixture("search_stitch.json") }
        val cards = src.search("stitch").cards
        assertEquals(setOf("amber", "multicolor"), cards.mapNotNull { LorcanaTraits.colorGroup(it) }.toSet())
        assertEquals("character", LorcanaTraits.type(cards.first()))
        assert(LorcanaTraits.rarityRank("Iconic") > LorcanaTraits.rarityRank("Super_rare"))
        val (one, _) = source { _, _ -> HttpStatusCode.OK to fixture("elsa.json") }
        assertEquals(8.0, LorcanaTraits.cost(one.byPrinting("1", "0207")!!))
    }
}
