package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.scan.*
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class PrintingSimilarityTest {
    private val hints = object : CardRecognizerHints {
        override val nameRegion = Region(0.07f, 0.045f, 0.93f, 0.095f)
        override val infoLineRegion = Region(0.04f, 0.9f, 0.55f, 0.98f)
        override val artRegion = Region(0.08f, 0.11f, 0.92f, 0.55f)
        override val setSymbolRegion = Region(0.78f, 0.535f, 0.95f, 0.625f)
        override fun parseInfoLine(text: String) = null
    }

    /** Same art (seed 1) in three frames, and a reprint that differs only in its set symbol. */
    private val tan = SyntheticCards.card(1)
    private val blue = SyntheticCards.card(1, frame = SyntheticCards.rgb(70, 110, 170))
    private val silver = SyntheticCards.card(1, frame = SyntheticCards.rgb(200, 200, 205))
    private val tanOtherSymbol = withSymbol(tan, SyntheticCards.rgb(200, 150, 30))
    private val tanSymbol = withSymbol(tan, SyntheticCards.rgb(20, 20, 20))

    /** [card] with a small square "set symbol" on the right end of the type line. */
    private fun withSymbol(card: RasterImage, colour: Int): RasterImage {
        val px = card.argb.copyOf()
        for (y in (0.565f * card.height).toInt() until (0.605f * card.height).toInt())
            for (x in (0.85f * card.width).toInt() until (0.90f * card.width).toInt()) px[y * card.width + x] = colour
        return RasterImage(card.width, card.height, px)
    }

    /** A camera's take on [card]: darker, warmer, a bit soft. */
    private fun photographed(card: RasterImage): RasterImage {
        val px = IntArray(card.argb.size) { i ->
            val p = card.argb[i]
            SyntheticCards.rgb(
                (((p shr 16) and 0xFF) * 0.85 + 14).toInt(), (((p shr 8) and 0xFF) * 0.8 + 10).toInt(), ((p and 0xFF) * 0.72 + 6).toInt(),
            )
        }
        return RasterImage(card.width, card.height, px).warp(Quad.FULL, 400, 559) as RasterImage
    }

    private fun card(id: String) = CardSnapshot(GameId.MTG, id, "X", setCode = id, setName = id, collectorNumber = "1", images = CardImages(normal = id))

    @Test fun `a photo is closer to its own printing than to the same art in another frame`() {
        val scan = CardSignature.of(photographed(tan), hints)
        val own = scan.distances(CardSignature.of(tan, hints))
        for (other in listOf(blue, silver)) {
            val d = scan.distances(CardSignature.of(other, hints))
            assertTrue(own.layout < d.layout, "layout: own ${own.layout} vs other ${d.layout}")
        }
    }

    @Test fun `the set symbol area tells apart otherwise identical reprints`() {
        val scan = CardSignature.of(photographed(tanSymbol), hints)
        val own = scan.distances(CardSignature.of(tanSymbol, hints))
        val other = scan.distances(CardSignature.of(tanOtherSymbol, hints))
        assertTrue(own.symbol < other.symbol, "symbol: own ${own.symbol} vs other ${other.symbol}")
    }

    @Test fun `whole-card similarity ranks the right printing first`() = runTest {
        val catalog = mapOf("tan" to tanSymbol, "blue" to blue, "silver" to silver, "other-symbol" to tanOtherSymbol)
        val loads = mutableListOf<String>()
        val similarity = WholeCardSimilarity({ url -> loads += url; catalog[url] })
        val printings: List<Card> = catalog.keys.map(::card)
        val scores = similarity.similarity(photographed(tanSymbol), hints, printings)
        assertEquals("tan", scores.maxBy { it.value }.key, "scores: $scores")
        // Catalog images are summarised once.
        similarity.similarity(photographed(tanSymbol), hints, printings)
        assertEquals(4, loads.size)
    }

    @Test fun `the art matcher lets the look decide between printings with the same art`() = runTest {
        val scan = photographed(tanSymbol)
        val art = scan.crop(hints.artRegion)
        fun reprint(id: String) = CardSnapshot(GameId.MTG, id, "X", setCode = id, setName = id, collectorNumber = "1", images = CardImages(artCrop = "art", artId = "same", normal = id))
        val look = object : PrintingSimilarity {
            override suspend fun similarity(scan: ScanImage, hints: CardRecognizerHints, printings: List<Card>) =
                printings.associate { it.printingId to if (it.printingId == "b") 0.9 else 0.5 }
        }
        val result = RecognitionResult("X", null, listOf(ScanCandidate(reprint("a"), 0.45), ScanCandidate(reprint("b"), 0.45)), needsReview = true)
        val reranked = HashArtMatcher({ art }, listOf(HashArtMatcher.Look(look, 0.95))).rerank(scan, hints, result)
        assertEquals("b", reranked.best?.card?.printingId)
        assertEquals(0.9, reranked.best?.lookScore!!, 1e-9)
        // A clear winner with a well-read name needs no check.
        assertFalse(reranked.needsReview)
        // A close call does.
        val close = object : PrintingSimilarity {
            override suspend fun similarity(scan: ScanImage, hints: CardRecognizerHints, printings: List<Card>) =
                printings.associate { it.printingId to if (it.printingId == "b") 0.705 else 0.7 }
        }
        val closeCall = HashArtMatcher({ art }, listOf(HashArtMatcher.Look(close, 0.95))).rerank(scan, hints, result)
        assertEquals("b", closeCall.best?.card?.printingId)
        assertTrue(closeCall.needsReview)
        // Without a look comparison the two are a tie.
        val tie = HashArtMatcher({ art }).rerank(scan, hints, result)
        assertEquals(tie.candidates[0].confidence, tie.candidates[1].confidence)
    }
}
