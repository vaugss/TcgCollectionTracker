package app.tcgcollectiontracker.game.pokemon

import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.game.common.PacedHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PokemonTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    /** A TCGdex that answers GraphQL set and card queries and the REST paths in [rest]. */
    private fun source(rest: Map<String, String> = emptyMap(), cards: String = """{"data":{"cards":[]}}"""): Pair<TcgdexCardDataSource, MutableList<String>> {
        val seen = mutableListOf<String>()
        val engine = MockEngine { req ->
            val path = req.url.encodedPath.removePrefix("/v2/")
            val body = if (path == "graphql") {
                val q = String(req.body.toByteArray())
                seen += "graphql " + q
                if ("sets {" in q) fixture("sets.json") else cards
            } else {
                seen += path
                rest[path]
            }
            if (body == null) respond("""{"error":"not found"}""", HttpStatusCode.NotFound)
            else respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val http = PacedHttpClient(HttpClient(engine), Tcgdex.BASE_URL, "Test/1.0", "TCGdex", PacedHttpClient.Pacing.NONE)
        return TcgdexCardDataSource(http) to seen
    }

    @Test fun `maps a Pokémon with its attacks, energy symbols and variants`() = runTest {
        val (src, _) = source(rest = mapOf("en/cards/sv03.5-025" to fixture("pikachu_151.json")))
        val card = src.byId("sv03.5-025")!!
        assertEquals(GameId.POKEMON, card.game)
        assertEquals("Pikachu", card.name)
        assertEquals("MEW", card.setCode, "as printed")
        assertEquals("151", card.setName)
        assertEquals("025", card.collectorNumber)
        assertEquals("Common", card.rarity)
        assertEquals(setOf(Finish.NONFOIL, Finish.REVERSE_HOLO), card.finishes)
        assertEquals("https://assets.tcgdex.net/en/sv/sv03.5/025/high.webp", card.images.normal)
        assertEquals(AttrValue.Number(60.0), card.attributes[PokemonAttributes.HP])
        assertEquals(AttrValue.TextList(listOf("Lightning")), card.attributes[PokemonAttributes.TYPES])
        assertEquals(AttrValue.Text("Basic"), card.attributes[PokemonAttributes.STAGE])
        assertEquals(AttrValue.Text("2023-09-22"), card.attributes[PokemonAttributes.RELEASED], "from the set")
        val attacks = (card.attributes[PokemonAttributes.ATTACKS] as AttrValue.Text).value
        assertTrue("{Lightning}{Lightning}{Colorless} Pika Punch: 50" in attacks, attacks)
        assertEquals(AttrValue.Text("Fighting ×2"), card.attributes[PokemonAttributes.WEAKNESS])
    }

    @Test fun `search leaves out the digital Pocket cards and lists newest first`() = runTest {
        val (src, seen) = source(cards = fixture("search_charizard_ex.json"))
        val page = src.search("charizard ex")
        assertTrue(seen.any { it.startsWith("graphql") && "cards(" in it && "charizard" in it }, seen.toString())
        assertEquals(listOf("sv03.5-006", "g1-11"), page.cards.map { it.printingId }, "A2b is Pocket's")
        assertEquals(setOf(Finish.FOIL), page.cards.first().finishes)
        assertEquals(2, page.total)
        assertEquals(false, page.hasMore)
    }

    @Test fun `the name read on a card finds that card before longer names`() = runTest {
        // The oldest of the three becomes plain "Charizard"; newer "Charizard ex" cards come first in a search.
        val (src, _) = source(cards = fixture("search_charizard_ex.json").replace("\"Charizard EX\"", "\"Charizard\""))
        assertEquals("Charizard ex", src.search("charizard").cards.first().name)
        assertEquals("g1-11", src.fuzzyNamed("Charizard")?.printingId)
    }

    @Test fun `search matches every word, without punctuation or accents`() = runTest {
        val (src, seen) = source(cards = fixture("search_charizard_ex.json"))
        assertEquals(2, src.search("charizard  EX").cards.size)
        val query = seen.last { "cards(" in it }
        assertTrue("charizard" in query && "charizard ex" !in query, query)
        assertEquals(0, src.search("charizard vmax").cards.size)
        assertEquals(2, src.search("chàrizard ex!").cards.size)
    }

    @Test fun `finds a printing by the set code printed on it`() = runTest {
        val (src, seen) = source(rest = mapOf(
            "en/sets/sv03.5" to fixture("set_151.json"),
            "en/sets/sv03.5/025" to fixture("pikachu_151.json"),
        ))
        // "MEW 25": TCGdex knows 151 as sv03.5 and numbers it 025.
        val card = src.byPrinting("MEW", "25")!!
        assertEquals("sv03.5-025", card.printingId)
        assertTrue("en/sets/sv03.5/025" in seen, seen.toString())
        // Older sets by their online code.
        val (old, oldSeen) = source(rest = mapOf("en/sets/swsh3/136" to fixture("pikachu_151.json")))
        old.byPrinting("DAA", "136")
        assertTrue("en/sets/swsh3/136" in oldSeen, oldSeen.toString())
        assertNull(source().first.byPrinting("XYZ", "1"))
    }

    @Test fun `prices per finish from TCGplayer and Cardmarket`() = runTest {
        val (src, _) = source(rest = mapOf("en/cards/sv03.5-025" to fixture("pikachu_151.json")))
        val card = src.byId("sv03.5-025")!!
        val tcg = TcgdexPriceBroker(src, TcgdexPriceBroker.Market.TCGPLAYER_USD)
        val cm = TcgdexPriceBroker(src, TcgdexPriceBroker.Market.CARDMARKET_EUR)
        val normal = tcg.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL)!!
        assertEquals("USD", normal.price.currency)
        assertEquals("https://www.tcgplayer.com/product/517033", normal.url)
        val reverse = tcg.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.REVERSE_HOLO)!!
        assertTrue(reverse.price.amountMinor > normal.price.amountMinor)
        assertNull(tcg.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.FOIL), "no holo of this card")
        assertEquals("EUR", cm.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL)!!.price.currency)
        assertTrue(cm.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.REVERSE_HOLO) != null)
    }

    @Test fun `reads the info line`() {
        val h = PokemonRecognizerHints
        val sv = h.parseInfoLine("G MEW EN 025/165")!!
        assertEquals("MEW", sv.setCode); assertEquals("025", sv.collectorNumber); assertEquals("en", sv.langCode)
        // As OCR read a real card: no spaces, a letter after the set size, words around it.
        val run = h.parseInfoLine("When it is angered, Illus. Naoyo Kimura GMEWEN 025/165O energy stored")!!
        assertEquals("MEW", run.setCode); assertEquals("025", run.collectorNumber); assertEquals("en", run.langCode)
        assertNull(h.parseInfoLine("When it is angered, then")?.setCode)
        val ocr = h.parseInfoLine("H SFA EN O38/O64")!!
        assertEquals("SFA", ocr.setCode); assertEquals("038", ocr.collectorNumber)
        val old = h.parseInfoLine("Illus. Ken Sugimori 4/102")!!
        assertNull(old.setCode); assertEquals("4", old.collectorNumber)
        assertEquals("TG05", h.parseInfoLine("TG05/TG30")!!.collectorNumber)
        assertNull(h.parseInfoLine("weakness resistance retreat"))
    }

    @Test fun `sorts and charts by energy type, HP and category`() = runTest {
        val (src, _) = source(rest = mapOf("en/cards/sv03.5-025" to fixture("pikachu_151.json")))
        val card = src.byId("sv03.5-025")!!
        assertEquals("lightning", PokemonTraits.colorGroup(card))
        assertEquals(60.0, PokemonTraits.cost(card))
        assertEquals("pokémon", PokemonTraits.category(card))
        assert(PokemonTraits.rarityRank("Special illustration rare") > PokemonTraits.rarityRank("Double rare"))
    }
}
