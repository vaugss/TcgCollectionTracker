package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.scan.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.*

/** Synthetic card photos: a drawn card placed on a background at an angle, in perspective. */
internal object SyntheticCards {
    const val W = 630
    const val H = 880
    const val ASPECT = 63f / 88f

    fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** A card-like picture: black border, coloured frame, title bar, art box, text box with lines. */
    fun card(seed: Int, frame: Int = rgb(196, 170, 120)): RasterImage {
        val r = Random(seed)
        val blobs = List(10) { listOf(r.nextFloat(), r.nextFloat(), r.nextFloat() * 0.25f + 0.05f) to rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256)) }
        val px = IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            val u = x.toFloat() / W; val v = y.toFloat() / H
            when {
                u < 0.045f || u > 0.955f || v < 0.032f || v > 0.968f -> rgb(12, 12, 14)
                v in 0.045f..0.095f && u in 0.07f..0.93f -> rgb(225, 215, 190)
                v in 0.11f..0.55f && u in 0.08f..0.92f -> {
                    val au = (u - 0.08f) / 0.84f; val av = (v - 0.11f) / 0.44f
                    var c = rgb((90 + 60 * sin(au * 9)).toInt(), (80 + 50 * cos(av * 7)).toInt(), 140)
                    for ((b, col) in blobs) {
                        val d2 = (au - b[0]) * (au - b[0]) + (av - b[1]) * (av - b[1])
                        if (d2 < b[2] * b[2]) c = col
                    }
                    c
                }
                v in 0.56f..0.61f && u in 0.07f..0.93f -> rgb(225, 215, 190)
                v in 0.63f..0.89f && u in 0.08f..0.92f -> {
                    val line = ((v - 0.65f) / 0.04f).toInt()
                    val inText = (v - 0.65f) % 0.04f < 0.018f && u < 0.85f - (line % 3) * 0.1f && v > 0.65f
                    if (inText && (x / 7) % 5 != 0) rgb(30, 30, 30) else rgb(235, 228, 210)
                }
                else -> frame
            }
        }
        return RasterImage(W, H, px)
    }

    /** [card] drawn into a [pw] × [ph] photo with its corners at [corners] (fractions of the photo). */
    fun photo(card: RasterImage, corners: Quad, pw: Int = 900, ph: Int = 1200, background: (Int, Int) -> Int): RasterImage {
        val photoPts = corners.corners.map { Pair(it.x.toDouble() * pw, it.y.toDouble() * ph) }
        val cardPts = listOf(Pair(0.0, 0.0), Pair(card.width.toDouble(), 0.0), Pair(card.width.toDouble(), card.height.toDouble()), Pair(0.0, card.height.toDouble()))
        val toCard = checkNotNull(Homography.of(photoPts, cardPts))
        val px = IntArray(pw * ph) { i ->
            val x = i % pw; val y = i / pw
            val (cx, cy) = toCard.map(x + 0.5, y + 0.5)
            if (cx >= 0 && cy >= 0 && cx < card.width && cy < card.height) card[cx.toInt(), cy.toInt()] else background(x, y)
        }
        return RasterImage(pw, ph, px)
    }

    /** Corners of a card [scale] × the photo's height, centred at ([cx], [cy]), turned by [degrees]. */
    fun rotated(degrees: Double, scale: Double = 0.8, cx: Double = 0.5, cy: Double = 0.5, pw: Int = 900, ph: Int = 1200): Quad {
        val h = scale * ph; val w = h * ASPECT
        val a = Math.toRadians(degrees)
        fun pt(dx: Double, dy: Double): Pt {
            val x = cx * pw + dx * cos(a) - dy * sin(a)
            val y = cy * ph + dx * sin(a) + dy * cos(a)
            return Pt((x / pw).toFloat(), (y / ph).toFloat())
        }
        return Quad(pt(-w / 2, -h / 2), pt(w / 2, -h / 2), pt(w / 2, h / 2), pt(-w / 2, h / 2))
    }

    /** A smooth, unevenly lit surface (value noise on a 40-pixel grid, bilinear: no straight lines). */
    fun table(seed: Int, base: Int = 120): (Int, Int) -> Int {
        val r = Random(seed)
        val grid = 40
        val noise = Array(64) { FloatArray(64) { r.nextFloat() * 30f - 15f } }
        return { x, y ->
            val gx = x.toFloat() / grid; val gy = y.toFloat() / grid
            val x0 = gx.toInt(); val y0 = gy.toInt(); val fx = gx - x0; val fy = gy - y0
            fun n(i: Int, j: Int) = noise[j % 64][i % 64]
            val v = (n(x0, y0) * (1 - fx) + n(x0 + 1, y0) * fx) * (1 - fy) + (n(x0, y0 + 1) * (1 - fx) + n(x0 + 1, y0 + 1) * fx) * fy
            val c = (base + v).toInt()
            rgb(c, c - 10, c - 25)
        }
    }
}

class CardDetectorTest {
    private fun detect(img: RasterImage): Quad? {
        val s = maxOf(img.width, img.height).toFloat() / CardDetector.WORK_SIZE
        return CardDetector.find(img.gray((img.width / s).toInt(), (img.height / s).toInt()), SyntheticCards.ASPECT)
    }

    private fun assertNear(expected: Quad, actual: Quad?, tolerance: Float = 0.015f) {
        assertNotNull(actual, "no card found")
        expected.corners.zip(actual.corners).forEachIndexed { i, (e, a) ->
            assertTrue(abs(e.x - a.x) <= tolerance && abs(e.y - a.y) <= tolerance, "corner $i: expected $e, found $a")
        }
    }

    @Test fun `finds an upright card on a table`() {
        val truth = SyntheticCards.rotated(0.0, scale = 0.82)
        assertNear(truth, detect(SyntheticCards.photo(SyntheticCards.card(1), truth, background = SyntheticCards.table(1))))
    }

    @Test fun `finds turned cards`() {
        for ((i, deg) in listOf(-12.0, -6.0, -2.5, 3.0, 8.0, 14.0).withIndex()) {
            val truth = SyntheticCards.rotated(deg, scale = 0.78, cx = 0.5 + i % 2 * 0.03)
            assertNear(truth, detect(SyntheticCards.photo(SyntheticCards.card(10 + i), truth, background = SyntheticCards.table(i))))
        }
    }

    @Test fun `finds a card photographed at an angle`() {
        // The top of the card is further from the camera: narrower, and the sides lean in.
        val truth = Quad(Pt(0.22f, 0.12f), Pt(0.80f, 0.14f), Pt(0.90f, 0.90f), Pt(0.12f, 0.88f))
        assertNear(truth, detect(SyntheticCards.photo(SyntheticCards.card(3), truth, background = SyntheticCards.table(3, base = 170))))
    }

    @Test fun `takes the card edge, not the frame lines inside it`() {
        // A light card frame on a dark table: the strongest lines are inside the card.
        val truth = SyntheticCards.rotated(4.0, scale = 0.75)
        val card = SyntheticCards.card(4, frame = SyntheticCards.rgb(235, 235, 235))
        assertNear(truth, detect(SyntheticCards.photo(card, truth, background = SyntheticCards.table(4, base = 70))))
    }

    @Test fun `finds nothing in a photo without a card`() {
        val bg = SyntheticCards.table(5)
        assertNull(detect(RasterImage(900, 1200, IntArray(900 * 1200) { bg(it % 900, it / 900) })))
    }

    @Test fun `a card that already fills the image is left as it is`() {
        val card = SyntheticCards.card(6)
        assertSame(card, card.straightened(SyntheticCards.ASPECT))
    }

    @Test fun `straightening brings the art back to the catalog picture`() {
        val card = SyntheticCards.card(7)
        val art = Region(0.08f, 0.11f, 0.92f, 0.55f)
        val truth = SyntheticCards.rotated(9.0, scale = 0.7, cx = 0.48, cy = 0.52)
        val photo = SyntheticCards.photo(card, truth, background = SyntheticCards.table(7))
        val straight = photo.straightened(SyntheticCards.ASPECT)
        assertNotSame<ScanImage>(photo, straight)
        assertEquals(SyntheticCards.ASPECT, straight.width.toFloat() / straight.height, 0.01f)
        val catalog = ArtHash.of(card.crop(art))
        assertTrue(ArtHash.of(straight.crop(art)).distance(catalog) <= 6, "straightened art too far from the original")
        // Without straightening the same crop is much further off.
        assertTrue(ArtHash.of(photo.crop(art)).distance(catalog) > 12)
    }

    @Test fun `homography maps the four corners exactly`() {
        val from = listOf(0.0 to 0.0, 10.0 to 0.0, 10.0 to 20.0, 0.0 to 20.0)
        val to = listOf(3.0 to 4.0, 30.0 to 2.0, 33.0 to 41.0, 1.0 to 38.0)
        val h = assertNotNull(Homography.of(from, to))
        from.zip(to).forEach { (f, t) ->
            val (x, y) = h.map(f.first, f.second)
            assertEquals(t.first, x, 1e-6); assertEquals(t.second, y, 1e-6)
        }
    }
}
