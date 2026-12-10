package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.scan.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.Test
import kotlinx.serialization.json.*

/**
 * Offline evaluation of edition matching on real catalog images (not part of the normal test run:
 * it only runs when EVAL_DIR points at a folder made by the download script, with
 * printings.json and cands/<id>_normal.jpg, cands/<id>_art.jpg).
 *
 * 1. Makes a photo-like scan of every printing: info line blanked (as if unreadable), the card
 *    turned a little, in slight perspective, on a table, with exposure and white-balance changes,
 *    glare, blur and JPEG compression, framed like the app's single-card shot.
 * 2. For each scan, straightens it like the app does and measures every signal against every
 *    printing of the same card: art distance and the whole-card region distances.
 * Writes scans/ and signals.csv; the weights are then tuned on that table.
 */
class EditionEvaluation {
    private val dir = System.getenv("EVAL_DIR")?.let(::File)

    data class Printing(val id: String, val name: String, val set: String, val num: String, val ill: String)

    @Test fun evaluate() {
        val dir = dir ?: return
        val printings = Json.parseToJsonElement(File(dir, "printings.json").readText()).jsonArray.map {
            val o = it.jsonObject
            Printing(o["id"]!!.jsonPrimitive.content, o["name"]!!.jsonPrimitive.content, o["set"]!!.jsonPrimitive.content,
                o["num"]!!.jsonPrimitive.content, o["ill"]!!.jsonPrimitive.content)
        }.filter { File(dir, "cands/${it.id}_normal.jpg").exists() && File(dir, "cands/${it.id}_art.jpg").exists() }
        val scans = File(dir, "scans").apply { mkdirs() }
        val hints = MtgRecognizerHints

        // Catalog side, once per printing.
        val sig = printings.associate { it.id to CardSignature.of(load(File(dir, "cands/${it.id}_normal.jpg")), hints) }
        val art = printings.associate { it.id to HashArtMatcher.artHashes(load(File(dir, "cands/${it.id}_art.jpg"))) }

        val out = StringBuilder("scan,target,cand,sameIll,straightened,art,layout,shape,symbol\n")
        var straightenedCount = 0
        for ((n, p) in printings.withIndex()) {
            val file = File(scans, "${p.id}.jpg")
            if (!file.exists()) writeJpeg(photo(load(File(dir, "cands/${p.id}_normal.jpg")), Random(n)), file, 0.72f)
            val photo = load(file)
            val straight = photo.straightened(CARD_ASPECT, 1600)
            val wasStraightened = straight !== photo
            if (wasStraightened) straightenedCount++
            // Like the app: without a card outline, the guide part of the shot.
            val card = if (wasStraightened) straight else photo.crop(GUIDE)
            val mine = CardSignature.of(card, hints)
            val scanArt = HashArtMatcher.scanHashes(card, hints.artRegion)
            for (c in printings.filter { it.name == p.name }) {
                val d = mine.distances(sig.getValue(c.id))
                val a = HashArtMatcher.distance(scanArt, art.getValue(c.id))
                out.append("${p.id},${p.id},${c.id},${c.ill == p.ill},$wasStraightened,$a,")
                    .append(listOf(d.layout, d.shape, d.symbol).joinToString(",") { "%.4f".format(it) })
                    .append('\n')
            }
        }
        File(dir, "signals.csv").writeText(out.toString())
        println("scans: ${printings.size}, straightened: $straightenedCount")
    }

    companion object {
        const val CARD_ASPECT = 63f / 88f
        /** The app's single-card shot is the guide plus 12% of it on every side. */
        private const val MARGIN = 0.12f
        private val GUIDE = (MARGIN / (1 + 2 * MARGIN)).let { m -> Region(m, m, 1 - m, 1 - m) }

        fun load(f: File): RasterImage {
            val b = ImageIO.read(f)
            return RasterImage(b.width, b.height, b.getRGB(0, 0, b.width, b.height, null, 0, b.width))
        }

        fun writeJpeg(img: RasterImage, f: File, quality: Float) {
            val b = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
            b.setRGB(0, 0, img.width, img.height, img.argb, 0, img.width)
            val w = ImageIO.getImageWritersByFormatName("jpg").next()
            val p = w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
            f.outputStream().use { os -> ImageIO.createImageOutputStream(os).use { ios -> w.output = ios; w.write(null, IIOImage(b, null, null), p) } }
            w.dispose()
        }

        private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

        /** A phone-photo-like shot of [card] (a catalog image), framed like the app's single-card shot. */
        fun photo(card: RasterImage, r: Random): RasterImage {
            val c = blankInfoLine(card)
            val pw = (c.width * (1 + 2 * MARGIN)).roundToInt(); val ph = (c.height * (1 + 2 * MARGIN)).roundToInt()
            // The card roughly in the guide: 92–100% of its size, a little off centre, turned up to 3°,
            // each corner nudged up to 1.5% (perspective).
            val scale = 0.92 + r.nextDouble() * 0.08
            val deg = (r.nextDouble() * 2 - 1) * 3
            val cx = 0.5 + (r.nextDouble() * 2 - 1) * 0.025; val cy = 0.5 + (r.nextDouble() * 2 - 1) * 0.025
            val h = scale * c.height; val w = h * CARD_ASPECT
            val a = Math.toRadians(deg)
            fun pt(dx: Double, dy: Double) = Pair(
                cx * pw + dx * kotlin.math.cos(a) - dy * kotlin.math.sin(a) + (r.nextDouble() * 2 - 1) * 0.015 * pw,
                cy * ph + dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a) + (r.nextDouble() * 2 - 1) * 0.015 * ph,
            )
            val corners = listOf(pt(-w / 2, -h / 2), pt(w / 2, -h / 2), pt(w / 2, h / 2), pt(-w / 2, h / 2))
            val toCard = Homography.of(corners, listOf(0.0 to 0.0, c.width.toDouble() to 0.0, c.width.toDouble() to c.height.toDouble(), 0.0 to c.height.toDouble()))!!
            val base = listOf(70, 110, 150, 190)[r.nextInt(4)]
            val noise = Array(32) { FloatArray(32) { r.nextFloat() * 30f - 15f } }
            // Exposure, contrast and white balance of this "camera".
            val gain = 0.82 + r.nextDouble() * 0.3; val offset = (r.nextDouble() * 2 - 1) * 0.06
            val wb = DoubleArray(3) { 1 + (r.nextDouble() * 2 - 1) * 0.06 }
            val glare = r.nextDouble() < 0.6
            val gx = r.nextDouble() * pw; val gy = r.nextDouble() * ph
            val gr = (0.12 + r.nextDouble() * 0.13) * pw; val ga = 0.3 + r.nextDouble() * 0.3
            val px = IntArray(pw * ph) { i ->
                val x = i % pw; val y = i / pw
                val (sx, sy) = toCard.map(x + 0.5, y + 0.5)
                val src = if (sx >= 0 && sy >= 0 && sx < c.width && sy < c.height) c[sx.toInt(), sy.toInt()] else {
                    // Smooth value noise (bilinear), so the table has no straight edges of its own.
                    val gx2 = x / 40f; val gy2 = y / 40f
                    val x0 = gx2.toInt(); val y0 = gy2.toInt(); val fx = gx2 - x0; val fy = gy2 - y0
                    fun n(i: Int, j: Int) = noise[j % 32][i % 32]
                    val v = (n(x0, y0) * (1 - fx) + n(x0 + 1, y0) * fx) * (1 - fy) + (n(x0, y0 + 1) * (1 - fx) + n(x0 + 1, y0 + 1) * fx) * fy
                    rgb((base + v).toInt(), (base - 8 + v).toInt(), (base - 20 + v).toInt())
                }
                val gl = if (glare) ga * exp(-((x - gx) * (x - gx) + (y - gy) * (y - gy)) / (gr * gr)) else 0.0
                fun ch(v: Int, k: Int): Int {
                    var f = ((v / 255.0 - 0.5) * gain + 0.5 + offset) * wb[k]
                    f += (1 - f) * gl
                    return (f * 255).roundToInt()
                }
                rgb(ch((src shr 16) and 0xFF, 0), ch((src shr 8) and 0xFF, 1), ch(src and 0xFF, 2))
            }
            return blur(RasterImage(pw, ph, px), passes = 1 + r.nextInt(2))
        }

        /** Paints over the info line (bottom left) with the colour beside it, as if it could not be read. */
        private fun blankInfoLine(c: RasterImage): RasterImage {
            val px = c.argb.copyOf()
            val x0 = (0.035 * c.width).toInt(); val x1 = (0.62 * c.width).toInt()
            val y0 = (0.895 * c.height).toInt(); val y1 = (0.975 * c.height).toInt()
            for (y in y0 until y1) {
                val fill = c[max(1, x0 - 6), y]
                for (x in x0 until x1) px[y * c.width + x] = fill
            }
            return RasterImage(c.width, c.height, px)
        }

        private fun blur(img: RasterImage, passes: Int): RasterImage {
            var cur = img
            repeat(passes) {
                val w = cur.width; val h = cur.height; val src = cur.argb
                cur = RasterImage(w, h, IntArray(w * h) { i ->
                    val x = i % w; val y = i / w
                    var r = 0; var g = 0; var b = 0; var n = 0
                    for (dy in -1..1) for (dx in -1..1) {
                        val xx = (x + dx).coerceIn(0, w - 1); val yy = (y + dy).coerceIn(0, h - 1)
                        val p = src[yy * w + xx]; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
                    }
                    rgb(r / n, g / n, b / n)
                })
            }
            return cur
        }
    }
}
