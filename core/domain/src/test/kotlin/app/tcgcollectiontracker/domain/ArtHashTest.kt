package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.scan.*
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.test.runTest

/** Plain RGB-less test image: luminance values with box-filter downscaling. */
private class PixelImage(override val width: Int, override val height: Int, val px: (Int, Int) -> Float) : ScanImage {
    override fun crop(region: Region): ScanImage {
        val l = (region.left * width).roundToInt(); val t = (region.top * height).roundToInt()
        val w = ((region.right - region.left) * width).roundToInt(); val h = ((region.bottom - region.top) * height).roundToInt()
        return PixelImage(w, h) { x, y -> px(x + l, y + t) }
    }
    override fun gray(w: Int, h: Int): GrayImage {
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = x * width / w; val x1 = maxOf(x0 + 1, (x + 1) * width / w)
            val y0 = y * height / h; val y1 = maxOf(y0 + 1, (y + 1) * height / h)
            var sum = 0f
            for (yy in y0 until y1) for (xx in x0 until x1) sum += px(xx, yy)
            out[y * w + x] = sum / ((x1 - x0) * (y1 - y0))
        }
        return GrayImage(w, h, out)
    }
    override fun warp(quad: Quad, w: Int, h: Int): ScanImage = error("not used")
    override fun rgb(w: Int, h: Int): RgbImage = gray(w, h).let { RgbImage(w, h, it.pixels, it.pixels, it.pixels) }
}

/** A smooth random "painting": a few random blobs and waves, so it has real structure. */
private fun painting(seed: Int, w: Int = 400, h: Int = 300): PixelImage {
    val r = Random(seed)
    val blobs = List(8) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat() * 0.3f + 0.05f) }
    val f1 = r.nextFloat() * 8 + 2; val f2 = r.nextFloat() * 8 + 2
    return PixelImage(w, h) { x, y ->
        val u = x.toFloat() / w; val v = y.toFloat() / h
        var s = 0.3f * sin(u * f1 + v * f2)
        for ((bx, by, rad) in blobs) {
            val d2 = (u - bx) * (u - bx) + (v - by) * (v - by)
            s += if (d2 < rad * rad) 0.5f else 0f
        }
        (s * 0.5f + 0.3f).coerceIn(0f, 1f)
    }
}

class ArtHashTest {
    @Test fun `identical images have distance 0`() {
        assertEquals(0, ArtHash.of(painting(1)).distance(ArtHash.of(painting(1))))
    }

    @Test fun `brightened and resized copies stay close`() {
        val a = painting(2)
        val brighter = PixelImage(a.width, a.height) { x, y -> (a.px(x, y) * 0.8f + 0.15f).coerceIn(0f, 1f) }
        val small = PixelImage(160, 120) { x, y -> a.px(x * a.width / 160, y * a.height / 120) }
        val noisy = Random(9).let { rnd -> val n = FloatArray(a.width * a.height) { (rnd.nextFloat() - 0.5f) * 0.08f }
            PixelImage(a.width, a.height) { x, y -> (a.px(x, y) + n[y * a.width + x]).coerceIn(0f, 1f) } }
        val h = ArtHash.of(a)
        assertTrue(h.distance(ArtHash.of(brighter)) <= 6, "brighter: ${h.distance(ArtHash.of(brighter))}")
        assertTrue(h.distance(ArtHash.of(small)) <= 6, "smaller: ${h.distance(ArtHash.of(small))}")
        assertTrue(h.distance(ArtHash.of(noisy)) <= 8, "noisy: ${h.distance(ArtHash.of(noisy))}")
    }

    @Test fun `different images are far apart`() {
        val h = ArtHash.of(painting(3))
        for (seed in 4..10) {
            val d = h.distance(ArtHash.of(painting(seed)))
            assertTrue(d > HashArtMatcher.MAX_DISTANCE, "seed $seed: $d")
        }
    }

    @Test fun `matcher moves the printing with the matching art to the top`() = runTest {
        val art = mapOf("a" to painting(20), "b" to painting(21))
        // A card whose art region (the whole image here) is painting 21.
        val scan = painting(21)
        val hints = object : CardRecognizerHints {
            override val nameRegion = Region(0f, 0f, 1f, 0.1f)
            override val infoLineRegion = Region(0f, 0.9f, 1f, 1f)
            override val artRegion = Region(0f, 0f, 1f, 1f)
            override fun parseInfoLine(text: String) = null
        }
        fun card(id: String) = CardSnapshot(GameId.MTG, id, "X", setCode = id, setName = id, collectorNumber = "1", images = CardImages(artCrop = id))
        val result = RecognitionResult("X", null, listOf(ScanCandidate(card("a"), 0.5), ScanCandidate(card("b"), 0.5)), needsReview = true)
        val reranked = HashArtMatcher({ url -> art[url] }).rerank(scan, hints, result)
        assertEquals("b", reranked.best?.card?.printingId)
        assertEquals(0, reranked.best?.artDistance)

        // Name, set and number all read: a poor art crop does not send it to review.
        val exact = RecognitionResult("X", null, listOf(ScanCandidate(card("a"), 1.0)), needsReview = false)
        assertFalse(HashArtMatcher({ url -> art[url] }).rerank(scan, hints, exact).needsReview)
        // Name only, and the art does not match: review.
        val nameOnly = RecognitionResult("X", null, listOf(ScanCandidate(card("a"), 0.45)), needsReview = true)
        assertTrue(HashArtMatcher({ url -> art[url] }).rerank(scan, hints, nameOnly).needsReview)
    }

    @Test fun `an exact read downloads no pictures`() = runTest {
        val hints = object : CardRecognizerHints {
            override val nameRegion = Region(0f, 0f, 1f, 0.1f)
            override val infoLineRegion = Region(0f, 0.9f, 1f, 1f)
            override val artRegion = Region(0f, 0.1f, 1f, 0.6f)
            override fun parseInfoLine(text: String) = null
        }
        val loaded = mutableListOf<String>()
        fun card(id: String) = CardSnapshot(GameId.MTG, id, "X", setCode = id, setName = id, collectorNumber = "1", images = CardImages(artCrop = id))
        val exact = RecognitionResult("X", null, listOf(ScanCandidate(card("a"), 1.0), ScanCandidate(card("b"), 0.5)), needsReview = true)
        val out = HashArtMatcher({ url -> loaded += url; painting(1) }).rerank(painting(2), hints, exact)
        assertEquals(emptyList(), loaded)
        assertFalse(out.needsReview)
        assertEquals("a", out.best?.card?.printingId)
    }

    @Test fun `without an art image the card image is cropped where the game prints its art`() = runTest {
        // Cards whose art fills the top half; the scan is printing b's card.
        val hints = object : CardRecognizerHints {
            override val nameRegion = Region(0f, 0f, 1f, 0.1f)
            override val infoLineRegion = Region(0f, 0.9f, 1f, 1f)
            override val artRegion = Region(0f, 0f, 1f, 0.5f)
            override fun parseInfoLine(text: String) = null
        }
        fun cardImage(seed: Int) = painting(seed, 300, 400).let { art ->
            PixelImage(300, 400) { x, y -> if (y < 200) art.px(x, y) else 0.9f }
        }
        val cards = mapOf("a.png" to cardImage(30), "b.png" to cardImage(31))
        fun card(id: String) = CardSnapshot(GameId.POKEMON, id, "X", setCode = id, setName = id, collectorNumber = "1", images = CardImages(small = "$id.png"))
        val result = RecognitionResult("X", null, listOf(ScanCandidate(card("a"), 0.5), ScanCandidate(card("b"), 0.5)), needsReview = true)
        val reranked = HashArtMatcher({ url -> cards[url] }).rerank(cardImage(31), hints, result)
        assertEquals("b", reranked.best?.card?.printingId)
        assertEquals(0, reranked.best?.artDistance)
    }
}
