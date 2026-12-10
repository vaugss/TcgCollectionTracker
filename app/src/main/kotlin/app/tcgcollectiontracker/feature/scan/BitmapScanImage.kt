package app.tcgcollectiontracker.feature.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Color
import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.scan.GrayImage
import app.tcgcollectiontracker.domain.scan.Quad
import app.tcgcollectiontracker.domain.scan.RgbImage
import app.tcgcollectiontracker.domain.scan.ScanImage
import kotlin.math.roundToInt

/** [ScanImage] over an Android bitmap. */
class BitmapScanImage(val bitmap: Bitmap) : ScanImage {
    override val width get() = bitmap.width
    override val height get() = bitmap.height

    override fun crop(region: Region): ScanImage {
        val l = (region.left * width).roundToInt().coerceIn(0, width - 1)
        val t = (region.top * height).roundToInt().coerceIn(0, height - 1)
        val r = (region.right * width).roundToInt().coerceIn(l + 1, width)
        val b = (region.bottom * height).roundToInt().coerceIn(t + 1, height)
        return BitmapScanImage(Bitmap.createBitmap(bitmap, l, t, r - l, b - t))
    }

    override fun upscaled(minWidth: Int): ScanImage {
        if (width >= minWidth) return this
        val f = minWidth.toFloat() / width
        return BitmapScanImage(Bitmap.createScaledBitmap(bitmap, minWidth, (height * f).roundToInt(), true))
    }

    override fun warp(quad: Quad, w: Int, h: Int): ScanImage {
        val src = quad.corners.flatMap { listOf(it.x * width, it.y * height) }.toFloatArray()
        val dst = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        val m = Matrix().apply { setPolyToPoly(src, 0, dst, 0, 4) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bitmap, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return BitmapScanImage(out)
    }

    override fun rgb(w: Int, h: Int): RgbImage {
        val small = scaled(w, h)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        return RgbImage(
            w, h,
            FloatArray(px.size) { Color.red(px[it]) / 255f },
            FloatArray(px.size) { Color.green(px[it]) / 255f },
            FloatArray(px.size) { Color.blue(px[it]) / 255f },
        )
    }

    /**
     * Scaled to [w] × [h] by halving first: one bilinear step from a large photo to a thumbnail
     * only looks at a few pixels per output pixel (aliasing); halving averages them all.
     */
    private fun scaled(w: Int, h: Int): Bitmap {
        var b = bitmap
        while (b.width >= w * 4 && b.height >= h * 4) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        return Bitmap.createScaledBitmap(b, w, h, true)
    }

    override fun gray(w: Int, h: Int): GrayImage {
        val small = scaled(w, h)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        return GrayImage(w, h, FloatArray(px.size) { i ->
            val c = px[i]
            (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        })
    }
}
