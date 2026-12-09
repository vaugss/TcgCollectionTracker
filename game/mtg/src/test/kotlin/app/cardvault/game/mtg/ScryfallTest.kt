package app.cardvault.game.mtg

import app.cardvault.domain.card.CardSourceException
import app.cardvault.domain.model.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class ScryfallTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun client(handler: (path: String) -> Pair<HttpStatusCode, String>): Pair<ScryfallClient, MutableList<String>> {
        val seen = mutableListOf<String>()
        val engine = MockEngine { req ->
            seen += req.url.encodedPath + (req.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: "")
            assertEquals("TcgCollectionTrackerTest/1.0", req.headers[HttpHeaders.UserAgent])
            assertEquals("application/json", req.headers[HttpHeaders.Accept])
            val (status, body) = handler(req.url.encodedPath)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return ScryfallClient(HttpClient(engine), "TcgCollectionTrackerTest/1.0", minIntervalMillis = 0) to seen
    }

    @Test fun `maps a single-faced card`() {
        val card = ScryfallMapper.toCard(ScryfallClient.JSON.decodeFromString(fixture("sol_ring.json")))
        assertEquals("Sol Ring", card.name)
        assertEquals("CMM", card.setCode)
        assertEquals("410", card.collectorNumber)
        assertEquals(setOf(Finish.NONFOIL, Finish.FOIL), card.finishes)
        assertEquals("https://cards.scryfall.io/normal/front/n.jpg", card.images.normal)
        assertNull(card.images.backNormal)
        assertEquals(AttrValue.Text("{1}"), card.attributes[MtgAttributes.MANA_COST])
        assertNull(card.attributes[MtgAttributes.COLORS], "empty color list is left out")
    }

    @Test fun `maps a double-faced card in another language`() {
        val card = ScryfallMapper.toCard(ScryfallClient.JSON.decodeFromString(fixture("dfc.json")))
        assertEquals(Lang.PT, card.lang)
        assertEquals("Investigador de Segredos", card.printedName)
        assertEquals("https://img/front.jpg", card.images.normal)
        assertEquals("https://img/back.jpg", card.images.backNormal)
        assertEquals(AttrValue.Text("{U}"), card.attributes[MtgAttributes.MANA_COST])
    }

    @Test fun `looks up a printing by set and number`() = runTest {
        val (c, seen) = client { HttpStatusCode.OK to fixture("sol_ring.json") }
        val card = ScryfallCardDataSource(c).byPrinting("CMM", "410", Lang.EN)
        assertEquals("Sol Ring", card?.name)
        assertEquals(listOf("/cards/cmm/410/en"), seen)
    }

    @Test fun `search with no match returns an empty page`() = runTest {
        val (c, _) = client { HttpStatusCode.NotFound to """{"object":"error","code":"not_found","status":404}""" }
        val page = ScryfallCardDataSource(c).search("zzzz")
        assertTrue(page.cards.isEmpty())
        assertFalse(page.hasMore)
    }

    @Test fun `searches only paper printings`() = runTest {
        val (c, seen) = client { HttpStatusCode.OK to """{"object":"list","total_cards":0,"has_more":false,"data":[]}""" }
        ScryfallCardDataSource(c).printingsOf("Lightning Bolt")
        val q = java.net.URLDecoder.decode(seen.single().substringAfter("q=").substringBefore('&'), "UTF-8")
        assertEquals("(!\"Lightning Bolt\") game:paper", q)
    }

    @Test fun `leaves out digital-only printings`() = runTest {
        val sol = ScryfallClient.JSON.decodeFromString<ScryfallCard>(fixture("sol_ring.json"))
        val paper = sol.copy(id = "paper", games = listOf("paper", "mtgo"))
        val mtgo = sol.copy(id = "mtgo", set = "prm", games = listOf("mtgo"), digital = true)
        val arena = sol.copy(id = "arena", games = listOf("arena"), digital = true)
        val list = """{"object":"list","total_cards":3,"has_more":false,"data":[${listOf(mtgo, paper, arena).joinToString(",") { ScryfallClient.JSON.encodeToString(ScryfallCard.serializer(), it) }}]}"""
        val (c, _) = client { path -> HttpStatusCode.OK to if (path.startsWith("/cards/search")) list else ScryfallClient.JSON.encodeToString(ScryfallCard.serializer(), if ("paper" in path) paper else mtgo) }
        val source = ScryfallCardDataSource(c)
        assertEquals(listOf("paper"), source.search("Sol Ring").cards.map { it.printingId })
        assertNull(source.byId("mtgo"))
        assertNull(source.byPrinting("prm", "1", null))
        assertEquals("paper", source.byId("paper")?.printingId)
        // A fuzzy name lookup that lands on a digital printing falls back to a paper one.
        assertEquals("paper", source.fuzzyNamed("sol rng")?.printingId)
    }

    @Test fun `rate limit surfaces as a card source error`() = runTest {
        val (c, _) = client { HttpStatusCode.TooManyRequests to "{}" }
        assertFailsWith<CardSourceException> { ScryfallCardDataSource(c).byId("x") }
    }

    @Test fun `price broker picks the price for the finish and market`() = runTest {
        val (c, _) = client { HttpStatusCode.OK to fixture("sol_ring.json") }
        val card = ScryfallMapper.toCard(ScryfallClient.JSON.decodeFromString(fixture("sol_ring.json")))
        val usd = ScryfallPriceBroker(c, ScryfallPriceBroker.Market.TCGPLAYER_USD)
        val eur = ScryfallPriceBroker(c, ScryfallPriceBroker.Market.CARDMARKET_EUR)

        val foilUsd = usd.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.FOIL)!!
        assertEquals(Money(310, "USD"), foilUsd.price)
        assertFalse(foilUsd.conditionSpecific)
        assertEquals("https://tcgplayer.example/sol-ring", foilUsd.url)

        assertEquals(Money(120, "EUR"), eur.quote(card, Lang.DE, Condition.PLAYED, Finish.NONFOIL)!!.price)
        assertNull(usd.quote(card, Lang.EN, Condition.NEAR_MINT, Finish.ETCHED), "no etched price")
    }

    @Test fun `parses the modern info line`() {
        val info = MtgRecognizerHints.parseInfoLine("0123 R\nONE • EN")!!
        assertEquals("ONE", info.setCode)
        assertEquals("123", info.collectorNumber)
        assertEquals("en", info.langCode)

        val old = MtgRecognizerHints.parseInfoLine("221/249 C\nM20 · PT")!!
        assertEquals("M20", old.setCode)
        assertEquals("221", old.collectorNumber)
        assertEquals("pt", old.langCode)

        assertNull(MtgRecognizerHints.parseInfoLine("Illus. Somebody"))
    }

    @Test fun `splits a planeswalker type line`() {
        val t = MtgTypeLine.parse("Legendary Planeswalker — Teferi")!!
        assertEquals(listOf("Legendary"), t.supertypes)
        assertEquals(listOf("Planeswalker"), t.cardTypes)
        assertEquals(listOf("Teferi"), t.subtypes)
    }

    @Test fun `uses the front face of a double-faced type line`() {
        val t = MtgTypeLine.parse("Legendary Creature — Human Wizard // Creature — Human Insect")!!
        assertEquals(listOf("Legendary"), t.supertypes)
        assertEquals(listOf("Creature"), t.cardTypes)
        assertEquals(listOf("Human", "Wizard"), t.subtypes)
    }

    @Test fun `keeps several card types and no supertype`() {
        val t = MtgTypeLine.parse("Artifact Creature — Golem")!!
        assertEquals(emptyList(), t.supertypes)
        assertEquals(listOf("Artifact", "Creature"), t.cardTypes)
        assertEquals(listOf("Golem"), t.subtypes)
        assertEquals(MtgTypeLine(emptyList(), listOf("Instant"), emptyList()), MtgTypeLine.parse("Instant"))
        assertNull(MtgTypeLine.parse(null))
    }

    @Test fun `derives type attributes for cards saved with only a type line`() {
        val old = CardSnapshot(
            game = GameId.MTG, printingId = "x", name = "Teferi, Time Raveler", setCode = "WAR", setName = "War",
            collectorNumber = "221", attributes = mapOf(MtgAttributes.TYPE_LINE to AttrValue.Text("Legendary Planeswalker — Teferi")),
        )
        val shown = MtgGame(ScryfallCardDataSource(client { HttpStatusCode.NotFound to "" }.first)).displayAttributes(old)
        assertEquals(AttrValue.Text("Planeswalker"), shown[MtgAttributes.CARD_TYPES])
        assertEquals(AttrValue.Text("Legendary"), shown[MtgAttributes.SUPERTYPES])
        assertEquals(AttrValue.Text("Teferi"), shown[MtgAttributes.SUBTYPES])
    }

    @Test fun `splits a mana cost into symbols`() {
        assertEquals(
            listOf(SymbolText.Part.Symbol("1"), SymbolText.Part.Symbol("W"), SymbolText.Part.Symbol("U")),
            SymbolText.parse("{1}{W}{U}"),
        )
        assertEquals(
            listOf(SymbolText.Part.Symbol("2"), SymbolText.Part.Text(" // "), SymbolText.Part.Symbol("W/P")),
            SymbolText.parse("{2} // {W/P}"),
        )
        assertEquals(emptyList(), SymbolText.parse(""))
    }

    @Test fun `maps mana symbols to Scryfall images`() {
        val base = "https://svgs.scryfall.io/card-symbols/"
        assertEquals("${base}W.svg", MtgSymbols.imageUrl("W"))
        assertEquals("${base}10.svg", MtgSymbols.imageUrl("10"))
        assertEquals("${base}WU.svg", MtgSymbols.imageUrl("W/U"))
        assertEquals("${base}2W.svg", MtgSymbols.imageUrl("2/W"))
        assertEquals("${base}WP.svg", MtgSymbols.imageUrl("W/P"))
        assertEquals("${base}HALF.svg", MtgSymbols.imageUrl("½"))
        assertEquals("${base}INFINITY.svg", MtgSymbols.imageUrl("∞"))
        assertNull(MtgSymbols.imageUrl("not a symbol"))
    }
}