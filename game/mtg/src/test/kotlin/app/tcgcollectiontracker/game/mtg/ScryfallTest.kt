package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.card.CardSourceException
import app.tcgcollectiontracker.domain.card.CardSourceRateLimitedException
import app.tcgcollectiontracker.domain.model.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class ScryfallTest {
    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun client(handler: (path: String) -> Pair<HttpStatusCode, String>): Pair<ScryfallClient, MutableList<String>> {
        val seen = mutableListOf<String>()
        val engine = MockEngine { req ->
            seen += req.url.encodedPath + (req.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: "")
            assertEquals("TcgCollectionTrackerTest/1.0", req.headers[HttpHeaders.UserAgent])
            assertEquals("application/json;q=0.9,*/*;q=0.8", req.headers[HttpHeaders.Accept])
            val (status, body) = handler(req.url.encodedPath)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return ScryfallClient(HttpClient(engine), "TcgCollectionTrackerTest/1.0", ScryfallClient.Pacing.NONE) to seen
    }

    /** A client on Scryfall's real pacing in virtual time; records when each request went out. */
    private fun TestScope.pacedClient(
        handler: (path: String) -> Pair<HttpStatusCode, String>,
    ): Pair<ScryfallCardDataSource, MutableList<Pair<String, Long>>> {
        val sent = mutableListOf<Pair<String, Long>>()
        val engine = MockEngine { req ->
            sent += req.url.encodedPath to testScheduler.currentTime
            val (status, body) = handler(req.url.encodedPath)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = ScryfallClient(HttpClient(engine), "TcgCollectionTrackerTest/1.0", nowMillis = { testScheduler.currentTime })
        return ScryfallCardDataSource(client) to sent
    }

    private val emptyList = """{"object":"list","total_cards":0,"has_more":false,"data":[]}"""

    private fun gaps(sent: List<Pair<String, Long>>) = sent.zipWithNext { a, b -> b.second - a.second }

    @Test fun `searches go out at least 750 ms apart`() = runTest {
        val (source, sent) = pacedClient { HttpStatusCode.OK to emptyList }
        repeat(3) { source.search("bolt $it") }
        assertEquals(3, sent.size)
        assertEquals(listOf(750L, 750L), gaps(sent))
    }

    @Test fun `card lookups go out at least 150 ms apart`() = runTest {
        val (source, sent) = pacedClient { HttpStatusCode.OK to fixture("sol_ring.json") }
        repeat(3) { source.byId("id$it") }
        assertEquals(listOf(150L, 150L), gaps(sent))
    }

    @Test fun `mixed lookups keep both limits`() = runTest {
        val (source, sent) = pacedClient { path -> HttpStatusCode.OK to if (path.startsWith("/cards/search")) emptyList else fixture("sol_ring.json") }
        source.search("a")      // t = 0
        source.byId("x")        // 150 ms after anything
        source.search("b")      // 750 ms after the last search
        source.byId("y")        // 150 ms after that
        assertEquals(listOf(0L, 150L, 750L, 900L), sent.map { it.second })
    }

    @Test fun `parallel callers queue instead of bursting`() = runTest {
        val (source, sent) = pacedClient { HttpStatusCode.OK to emptyList }
        (1..4).map { async { source.search("q$it") } }.awaitAll()
        assertEquals(listOf(750L, 750L, 750L), gaps(sent))
    }

    @Test fun `a 429 waits 45 seconds (Scryfall's 30 with margin) and tries once more`() = runTest {
        var calls = 0
        val (source, sent) = pacedClient { calls++; if (calls == 1) HttpStatusCode.TooManyRequests to "{}" else HttpStatusCode.OK to fixture("sol_ring.json") }
        assertEquals("Sol Ring", source.byId("x")?.name)
        assertEquals(2, sent.size)
        assertEquals(45_000L, sent[1].second - sent[0].second)
        // Nothing else goes out during the cool-down either: later calls simply follow.
    }

    @Test fun `a second 429 gives up with a rate-limited error`() = runTest {
        val (source, sent) = pacedClient { HttpStatusCode.TooManyRequests to "{}" }
        val e = assertFailsWith<CardSourceRateLimitedException> { source.search("bolt") }
        assertEquals(2, sent.size)
        assertEquals(45_000L, e.retryAfterMillis)
    }

    @Test fun `no request is sent during the cool-down`() = runTest {
        var calls = 0
        val (source, sent) = pacedClient { path -> calls++; if (calls == 1) HttpStatusCode.TooManyRequests to "{}" else HttpStatusCode.OK to fixture("sol_ring.json") }
        val first = async { source.byId("x") }
        val second = async { source.byId("y") }
        first.await(); second.await()
        assertEquals(3, sent.size)
        assertTrue(sent.drop(1).all { it.second >= 45_000 }, "sent $sent")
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

    @Test fun `split and flip cards say how to turn them, double-faced ones don't`() {
        val split = ScryfallClient.JSON.decodeFromString<ScryfallCard>(
            """{"id":"s1","name":"Fire // Ice","lang":"en","set":"mh2","set_name":"Modern Horizons 2","collector_number":"290",
               "layout":"split","image_uris":{"normal":"https://img/split.jpg"},
               "card_faces":[{"name":"Fire","mana_cost":"{1}{R}"},{"name":"Ice","mana_cost":"{1}{U}"}]}"""
        )
        val card = ScryfallMapper.toCard(split)
        assertEquals(90, card.images.turn)
        assertNull(card.images.backNormal, "split cards have one face image")
        assertEquals(0, ScryfallMapper.toCard(ScryfallClient.JSON.decodeFromString(fixture("dfc.json"))).images.turn)
        assertEquals(listOf(180, -90, 0, 0), listOf("flip", "aftermath", "transform", null).map(ScryfallMapper::turnFor))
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

    @Test fun `a search can't step out of the paper-only filter`() = runTest {
        val (c, seen) = client { HttpStatusCode.OK to """{"object":"list","total_cards":0,"has_more":false,"data":[]}""" }
        ScryfallCardDataSource(c).search("bolt) or (game:arena")
        val q = java.net.URLDecoder.decode(seen.single().substringAfter("q=").substringBefore('&'), "UTF-8")
        assertEquals("(bolt or game:arena) game:paper", q)
        assertEquals("(a (b) c)", "(" + ScryfallClient.balanced("a (b) c") + ")")
    }

    @Test fun `set and number from a scan stay path segments`() = runTest {
        val (c, seen) = client { HttpStatusCode.NotFound to """{"object":"error","code":"not_found","status":404}""" }
        ScryfallCardDataSource(c).byPrinting("cmm/../sets", "410?x", null)
        assertEquals(listOf("/cards/cmm%2F..%2Fsets/410%3Fx"), seen)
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

    @Test fun `repeated lookups within a day come from the cache`() = runTest {
        val (source, sent) = pacedClient { path -> if (path.endsWith("/missing")) HttpStatusCode.NotFound to "{}" else HttpStatusCode.OK to fixture("sol_ring.json") }
        repeat(3) { assertEquals("Sol Ring", source.byId("x")?.name) }
        repeat(2) { assertNull(source.byId("missing")) }
        assertEquals(listOf("/cards/x", "/cards/missing"), sent.map { it.first })
        // A day later Scryfall is asked again.
        testScheduler.advanceTimeBy(ScryfallCache.DAY_MILLIS)
        source.byId("x")
        assertEquals(3, sent.size)
    }

    @Test fun `the disk cache outlives the client`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("scryfall").toFile()
        try {
            var calls = 0
            fun newSource(): ScryfallCardDataSource {
                val engine = MockEngine { calls++; respond(fixture("sol_ring.json"), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
                val now = { testScheduler.currentTime }
                return ScryfallCardDataSource(ScryfallClient(HttpClient(engine), "t/1", ScryfallClient.Pacing.NONE, now, ScryfallCache(dir, nowMillis = now)))
            }
            newSource().printingsOf("Sol Ring")
            newSource().printingsOf("Sol Ring")
            assertEquals(1, calls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `rate limit surfaces as a card source error`() = runTest {
        // (With pacing switched off the 30 s cool-down is skipped; both tries get the 429.)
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