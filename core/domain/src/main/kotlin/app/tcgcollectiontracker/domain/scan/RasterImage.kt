package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A [ScanImage] over plain ARGB pixels, for platforms without their own image type (tests, the
 * desktop evaluation tools). Android uses a Bitmap-backed image instead.
 */
class RasterImage(override val width: Int, override val height: Int, val argb: IntArray) : ScanImage {
    init { require(argb.size == width * height) }

    operator fun get(x: Int, y: Int) = argb[y * width + x]

    override fun crop(region: Region): ScanImage {
        val l = (region.left * width).roundToInt().coerceIn(0, width - 1)
        val t = (region.top * height).roundToInt().coerceIn(0, height - 1)
        val r = (region.right * width).roundToInt().coerceIn(l + 1, width)
        val b = (region.bottom * height).roundToInt().coerceIn(t + 1, height)
        val w = r - l; val h = b - t
        return RasterImage(w, h, IntArray(w * h) { i -> argb[(t + i / w) * width + l + i % w] })
    }

    override fun upscaled(minWidth: Int): ScanImage {
        if (width >= minWidth) return this
        val h = (height * minWidth.toFloat() / width).roundToInt()
        return warp(Quad.FULL, minWidth, h)
    }

    override fun gray(w: Int, h: Int): GrayImage {
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            // Box filter: the mean of the source pixels this output pixel covers.
            val x0 = x * width / w; val x1 = maxOf(x0 + 1, (x + 1) * width / w)
            val y0 = y * height / h; val y1 = maxOf(y0 + 1, (y + 1) * height / h)
            var sum = 0f
            for (yy in y0 until y1) for (xx in x0 until x1) sum += luma(argb[yy * width + xx])
            out[y * w + x] = sum / ((x1 - x0) * (y1 - y0))
        }
        return GrayImage(w, h, out)
    }

    override fun rgb(w: Int, h: Int): RgbImage {
        val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = x * width / w; val x1 = maxOf(x0 + 1, (x + 1) * width / w)
            val y0 = y * height / h; val y1 = maxOf(y0 + 1, (y + 1) * height / h)
            var sr = 0; var sg = 0; var sb = 0
            for (yy in y0 until y1) for (xx in x0 until x1) {
                val p = argb[yy * width + xx]
                sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
            }
            val n = 255f * (x1 - x0) * (y1 - y0)
            r[y * w + x] = sr / n; g[y * w + x] = sg / n; b[y * w + x] = sb / n
        }
        return RgbImage(w, h, r, g, b)
    }

    override fun warp(quad: Quad, w: Int, h: Int): ScanImage {
        val src = quad.corners.map { Pair(it.x.toDouble() * width, it.y.toDouble() * height) }
        val dst = listOf(Pair(0.0, 0.0), Pair(w.toDouble(), 0.0), Pair(w.toDouble(), h.toDouble()), Pair(0.0, h.toDouble()))
        val hm = checkNotNull(Homography.of(dst, src)) { "degenerate quad $quad" }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val (sx, sy) = hm.map(x + 0.5, y + 0.5)
            out[y * w + x] = sample(sx - 0.5, sy - 0.5)
        }
        return RasterImage(w, h, out)
    }

    /** Bilinear sample at a pixel position; outside the image the nearest edge pixel. */
    private fun sample(x: Double, y: Double): Int {
        val x0 = floor(x).toInt(); val y0 = floor(y).toInt()
        val fx = x - x0; val fy = y - y0
        fun px(xx: Int, yy: Int) = argb[yy.coerceIn(0, height - 1) * width + xx.coerceIn(0, width - 1)]
        val a = px(x0, y0); val b = px(x0 + 1, y0); val c = px(x0, y0 + 1); val d = px(x0 + 1, y0 + 1)
        fun ch(shift: Int): Int {
            fun v(p: Int) = (p shr shift) and 0xFF
            val top = v(a) * (1 - fx) + v(b) * fx
            val bottom = v(c) * (1 - fx) + v(d) * fx
            return (top * (1 - fy) + bottom * fy).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    companion object {
        fun luma(p: Int): Float = (0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)) / 255f
    }
}
