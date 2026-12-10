package app.cardvault.game.mtg

import app.cardvault.domain.card.CardDataSource
import app.cardvault.domain.card.CardPage
import app.cardvault.domain.game.CardRecognizerHints.Region
import app.cardvault.domain.model.*
import app.cardvault.domain.scan.*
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
            return cards.maxByOrNull { TextSimilarity.similarity(name, it.name) }?.takeIf { TextSimilarity.similarity(name, it.name) > 0.6 }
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

    @Test fun `text similarity forgives case, accents and small misreads`() {
        assertEquals(1.0, TextSimilarity.similarity("Jötun Grunt", "jotun grunt"))
        assertTrue(TextSimilarity.similarity("Sol Rinq", "Sol Ring") > 0.8)
        assertTrue(TextSimilarity.similarity("Sol Ring", "Lightning Bolt") < 0.3)
    }
}
