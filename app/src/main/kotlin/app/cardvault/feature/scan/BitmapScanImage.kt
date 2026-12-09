package app.cardvault.feature.scan

import android.graphics.Bitmap
import android.graphics.Color
import app.cardvault.domain.game.CardRecognizerHints.Region
import app.cardvault.domain.scan.GrayImage
import app.cardvault.domain.scan.ScanImage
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

    override fun gray(w: Int, h: Int): GrayImage {
        val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        return GrayImage(w, h, FloatArray(px.size) { i ->
            val c = px[i]
            (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        })
    }
}
