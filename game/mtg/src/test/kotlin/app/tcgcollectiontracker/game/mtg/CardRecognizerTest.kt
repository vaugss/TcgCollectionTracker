package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.card.CardPage
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.scan.*
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class CardRecognizerTest {
    private fun card(id: String, name: String, set: String, number: String, lang: Lang = Lang.EN) = CardSnapshot(
        game = GameId.MTG, printingId = id, name = name, lang = lang, setCode = set, setName = set, collectorNumber = number,
    )

    private val teferiWar = card("t-war", "Teferi, Time Raveler", "WAR", "221")
    private val teferiMb2 = card("t-mb2", "Teferi, Time Raveler", "MB2", "91")
    private val teferiWarPt = card("t-war-pt", "Teferi, Time Raveler", "WAR", "221", Lang.PT)
    private val solCmm = card("s-cmm", "Sol Ring", "CMM", "410")
    private val solC21 = card("s-c21", "Sol Ring", "C21", "263")

    private class FakeSource(private val cards: List<Card>) : CardDataSource {
        val calls = mutableListOf<String>()
        override val game = GameId.MTG
        override suspend fun search(query: String, page: Int) = CardPage(emptyList(), 0, false)
        override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? {
            calls += "byPrinting $setCode $collectorNumber ${lang?.code}"
            return cards.firstOrNull {
                it.setCode.equals(setCode, true) && it.collectorNumber == collectorNumber.trimStart('0') && (lang == null || it.lang == lang)
            }
        }
        override suspend fun byId(printingId: String) = cards.firstOrNull { it.printingId == printingId }
        override suspend fun printingsOf(name: String) = cards.filter { it.name == name && it.lang == Lang.EN }
        override suspend fun fuzzyNamed(name: String): Card? {
            calls += "fuzzy $name"
            // Like Scryfall, one face's name finds a card with two ("Tumble": Rough // Tumble).
            fun sim(c: Card) = (c.name.split(" // ") + c.name).maxOf { TextSimilarity.similarity(name, it) }
            return cards.maxByOrNull(::sim)?.takeIf { sim(it) > 0.6 }
        }
    }

    private class FakeReader(private val lines: List<TextLine>) : CardTextReader {
        override suspend fun read(image: ScanImage) = lines
    }

    private object NoImage : ScanImage {
        override val width = 630
        override val height = 880
        override fun crop(region: Region) = this
        override fun gray(w: Int, h: Int) = GrayImage(w, h, FloatArray(w * h))
        override fun warp(quad: Quad, w: Int, h: Int) = this
        override fun rgb(w: Int, h: Int) = RgbImage(w, h, FloatArray(w * h), FloatArray(w * h), FloatArray(w * h))
        override fun turnedClockwise(): ScanImage = Turned
    }

    private object Turned : ScanImage by NoImage

    /**
     * Reads [upright] from the card as photographed, [band] from its name band alone and [turned]
     * from it turned clockwise.
     */
    private class TurningReader(
        private val upright: List<TextLine>,
        private val turned: List<TextLine>,
        private val band: List<TextLine> = emptyList(),
    ) : CardTextReader {
        var turnedReads = 0
        var bandReads = 0
        override suspend fun read(image: ScanImage) = when {
            image === Turned -> turned.also { turnedReads++ }
            image === Band -> band.also { bandReads++ }
            else -> upright
        }
    }

    private fun line(text: String, top: Float, left: Float = 0.08f, right: Float = 0.7f) =
        TextLine(text, Region(left, top, right, top + 0.035f))

    private val all = listOf(teferiWar, teferiMb2, teferiWarPt, solCmm, solC21)

    private suspend fun recognize(vararg lines: TextLine, source: FakeSource = FakeSource(all)) =
        CardRecognizer(MtgRecognizerHints, source, FakeReader(lines.toList())).recognize(NoImage)

    @Test fun `name and info line pick the exact printing`() = runTest {
        val r = recognize(
            line("Teferi, Time Raveler 1WU", 0.05f),
            line("Legendary Planeswalker — Teferi", 0.56f),
            line("221/264 R", 0.92f, right = 0.3f),
            line("WAR • EN Chris Rallis", 0.95f, right = 0.5f),
        )
        assertEquals("t-war", r.best?.card?.printingId)
        assertEquals("Teferi, Time Raveler", r.readName)
        assertFalse(r.needsReview)
    }

    @Test fun `a printing found by set and number with the read name needs no name lookup`() = runTest {
        val source = FakeSource(all)
        val r = recognize(
            line("Teferi, Time Raveler 1WU", 0.05f),
            line("221/264 R", 0.92f, right = 0.3f),
            line("WAR • EN Chris Rallis", 0.95f, right = 0.5f),
            source = source,
        )
        assertEquals("t-war", r.best?.card?.printingId)
        assertTrue(source.calls.none { it.startsWith("fuzzy") }, "calls ${source.calls}")
    }

    @Test fun `a misread name still finds the card, and the info line picks the language`() = runTest {
        val r = recognize(
            line("Tefen, Time Ravelcr", 0.05f),
            line("221/264 R", 0.92f, right = 0.3f),
            line("WAR • PT", 0.95f, right = 0.3f),
        )
        assertEquals("t-war-pt", r.best?.card?.printingId)
    }

    @Test fun `name alone gives all printings and asks for review`() = runTest {
        val r = recognize(line("Sol Ring", 0.05f), line("Artifact", 0.56f))
        assertEquals(setOf("s-cmm", "s-c21"), r.candidates.map { it.card.printingId }.toSet())
        assertTrue(r.needsReview)
    }

    @Test fun `info line alone is enough for a modern card`() = runTest {
        val source = FakeSource(all)
        val r = recognize(line("~~", 0.05f), line("0410 M", 0.92f, right = 0.3f), line("CMM • EN", 0.95f, right = 0.3f), source = source)
        assertEquals("s-cmm", r.best?.card?.printingId)
        assertTrue("byPrinting CMM 410 en" in source.calls)
    }

    @Test fun `rules text near the bottom is not taken for the set and language`() {
        // Real OCR of Kaito Shizuki (NEO 226): the last rules line sits just above the info line.
        val info = MtgRecognizerHints.parseInfoLine("put it onto the battlefield, then shuffle 226/302 M NEO •EN >YONGIAE CHOI")!!
        assertEquals("NEO", info.setCode)
        assertEquals("226", info.collectorNumber)
        assertEquals("en", info.langCode)
    }

    @Test fun `letter O read for zero in the collector number`() {
        // Real OCR of Aeronaut Cavalry (BRO 1) and Frostbridge Guard (WOE 14).
        assertEquals("1", MtgRecognizerHints.parseInfoLine("-Harbin, vanguard at O01/287 C BRO• EN >LORENZO MASTROIANNI")!!.collectorNumber)
        assertEquals("14", MtgRecognizerHints.parseInfoLine("C O014 WOE•EN PAUL ScoTT CANAYAN")!!.collectorNumber)
    }

    @Test fun `almost no text is an empty pocket`() = runTest {
        val r = recognize(line("x", 0.5f))
        assertTrue(r.looksEmpty)
        assertTrue(r.candidates.isEmpty())
    }

    // Rough // Tumble (TSR 186 and the old-frame PLC 114, which has no info line) as ML Kit read
    // it: the names run up the left edge, so an upright read finds rule text first.
    private val roughTsr = card("rt-tsr", "Rough // Tumble", "TSR", "186")
    private val roughPlc = card("rt-plc", "Rough // Tumble", "PLC", "114")
    private val commit = card("cm-akh", "Commit // Memory", "AKH", "211")
    private val splitCards = all + listOf(roughTsr, roughPlc, commit)
    private val roughUpright = listOf(
        TextLine("5@", Region(0.06f, 0.06f, 0.14f, 0.10f)),
        TextLine("Tumble deals 6 damage", Region(0.70f, 0.06f, 0.78f, 0.44f)),
        TextLine("Tumble", Region(0.07f, 0.30f, 0.14f, 0.43f)),
        TextLine("Rough", Region(0.07f, 0.79f, 0.14f, 0.90f)),
        TextLine("to each creature", Region(0.78f, 0.12f, 0.85f, 0.40f)),
        TextLine("Sorcery", Region(0.54f, 0.36f, 0.60f, 0.45f)),
    )
    // The same card turned clockwise: the left edge is on top, the bottom half (Rough) on the left.
    private val roughTurned = listOf(
        TextLine("Rough", Region(0.10f, 0.07f, 0.22f, 0.13f)),
        TextLine("Tumble", Region(0.57f, 0.07f, 0.70f, 0.13f)),
        TextLine("1@", Region(0.85f, 0.07f, 0.90f, 0.13f)),
        TextLine("Sorcery", Region(0.10f, 0.54f, 0.20f, 0.59f)),
        TextLine("Tumble deals 6 damage", Region(0.56f, 0.70f, 0.94f, 0.77f)),
    )

    @Test fun `a split card is named by the halves' names along its edge`() = runTest {
        val reader = TurningReader(roughUpright, roughTurned)
        val r = CardRecognizer(MtgRecognizerHints, FakeSource(splitCards), reader).recognize(BandedImage)
        assertEquals("Rough // Tumble", r.readName)
        assertEquals(setOf("rt-tsr", "rt-plc"), r.candidates.filter { it.textScore > 0.4 }.map { it.card.printingId }.toSet())
        assertEquals(1, reader.turnedReads)
    }

    @Test fun `a split card's info line picks its printing`() = runTest {
        val upright = roughUpright + listOf(line("186/289 U", 0.92f, right = 0.3f), line("TSR • EN LUCA ZONTINI", 0.95f, right = 0.5f))
        val r = CardRecognizer(MtgRecognizerHints, FakeSource(splitCards), TurningReader(upright, roughTurned)).recognize(BandedImage)
        assertEquals("rt-tsr", r.best?.card?.printingId)
        assertFalse(r.needsReview)
    }

    @Test fun `a card whose name is in place is not read again turned`() = runTest {
        val reader = TurningReader(listOf(line("Sol Ring", 0.05f), line("Artifact", 0.56f)), roughTurned)
        CardRecognizer(MtgRecognizerHints, FakeSource(splitCards), reader).recognize(BandedImage)
        assertEquals(0, reader.turnedReads)
        assertEquals(0, reader.bandReads)
    }

    @Test fun `a flip card read upside down is named from its name band`() = runTest {
        // Akki Lavarunner (CHK 153): ML Kit read only the upside-down half, Tok-Tok's.
        val akki = card("ak-chk", "Akki Lavarunner // Tok-Tok, Volcano Born", "CHK", "153")
        val whole = listOf(
            TextLine("1I dy 1uuotto ue 01 Bewep", Region(0.08f, 0.17f, 0.70f, 0.21f)),
            TextLine("Legendary Creature-Goblin Shaman 2/2", Region(0.08f, 0.66f, 0.90f, 0.70f)),
            TextLine("Tok-Tok, Volcano Born", Region(0.35f, 0.86f, 0.90f, 0.90f)),
        )
        val band = listOf(TextLine("Akki Lavarunner 3@", Region(0.05f, 0.2f, 0.6f, 0.8f)))
        val reader = TurningReader(whole, turned = emptyList(), band = band)
        val r = CardRecognizer(MtgRecognizerHints, FakeSource(splitCards + akki), reader).recognize(BandedImage)
        assertEquals("Akki Lavarunner", r.readName)
        assertEquals("ak-chk", r.best?.card?.printingId)
    }

    private object Band : ScanImage by NoImage {
        override val width = 1200
        override val height = 140
        override fun upscaled(minWidth: Int): ScanImage = this
    }

    private object BandedImage : ScanImage by NoImage {
        override fun crop(region: Region): ScanImage = if (region.top < 0.1f) Band else NoImage
    }

    @Test fun `one face's name matches the whole card`() = runTest {
        // Aftermath cards print the first half's name where a card's name goes.
        val r = recognize(
            line("Commit 3U", 0.05f), line("Instant", 0.50f),
            line("211/269 R", 0.92f, right = 0.3f), line("AKH • EN", 0.95f, right = 0.3f),
            source = FakeSource(splitCards),
        )
        assertEquals("cm-akh", r.best?.card?.printingId)
        assertFalse(r.needsReview)
    }

    @Test fun `a card's printed name matches the longer name the app gives it`() = runTest {
        // Flesh and Blood cards print no pitch color in the name; Lorcana prints the version on its own line.
        val snatch = card("sn", "Snatch (Red)", "WTR", "167")
        val elsa = card("el", "Elsa - Spirit of Winter", "WOE", "207")
        for ((read, c) in listOf("Snatch" to snatch, "Elsa" to elsa)) {
            val r = recognize(
                line(read, 0.05f),
                line("${c.collectorNumber}/264 R", 0.92f, right = 0.3f), line("${c.setCode} • EN", 0.95f, right = 0.3f),
                source = FakeSource(listOf(snatch, elsa)),
            )
            assertEquals(c.printingId, r.best?.card?.printingId)
            assertFalse(r.needsReview, read)
        }
    }

    @Test fun `text similarity forgives case, accents and small misreads`() {
        assertEquals(1.0, TextSimilarity.similarity("Jötun Grunt", "jotun grunt"))
        assertTrue(TextSimilarity.similarity("Sol Rinq", "Sol Ring") > 0.8)
        assertTrue(TextSimilarity.similarity("Sol Ring", "Lightning Bolt") < 0.3)
    }
}
