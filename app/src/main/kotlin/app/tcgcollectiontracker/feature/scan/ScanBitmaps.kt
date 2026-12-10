package app.tcgcollectiontracker.feature.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.camera.core.ImageProxy
import app.tcgcollectiontracker.domain.scan.straightened
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Bitmap helpers for scans: upright camera frames, crops, size limits and encoding. */
object ScanBitmaps {
    /** Long side scans are kept at: enough for text recognition and a sharp detail view. */
    const val MAX_SIDE = 1600

    /** The captured frame, limited to what the preview showed (its crop rect) and turned upright. */
    fun upright(image: ImageProxy): Bitmap {
        var bmp = image.toBitmap()
        val crop = image.cropRect
        if (crop.width() > 0 && crop.height() > 0 && (crop.width() != bmp.width || crop.height() != bmp.height) &&
            crop.right <= bmp.width && crop.bottom <= bmp.height
        ) {
            bmp = Bitmap.createBitmap(bmp, crop.left, crop.top, crop.width(), crop.height())
        }
        val degrees = image.imageInfo.rotationDegrees
        if (degrees == 0) return bmp
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    fun crop(src: Bitmap, box: IntBox): Bitmap {
        val w = box.width.coerceAtLeast(1)
        val h = box.height.coerceAtLeast(1)
        return Bitmap.createBitmap(src, box.left.coerceIn(0, src.width - w), box.top.coerceIn(0, src.height - h), w, h)
    }

    /**
     * The card in [shot], found and straightened; when no card outline is found, the [inner] part
     * of the shot (the guide), or the whole shot.
     */
    fun straighten(shot: Bitmap, inner: IntBox?): Bitmap {
        val image = BitmapScanImage(shot)
        val card = image.straightened(ScanGeometry.CARD_ASPECT, MAX_SIDE)
        return when {
            card !== image -> (card as BitmapScanImage).bitmap
            inner != null -> crop(shot, inner)
            else -> shot
        }
    }

    fun limit(src: Bitmap, maxSide: Int = MAX_SIDE): Bitmap {
        val side = max(src.width, src.height)
        if (side <= maxSide) return src
        val s = maxSide.toFloat() / side
        return Bitmap.createScaledBitmap(src, (src.width * s).roundToInt(), (src.height * s).roundToInt(), true)
    }

    fun webp(bmp: Bitmap, quality: Int = 88): ByteArray = ByteArrayOutputStream().use { out ->
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        bmp.compress(format, quality, out)
        out.toByteArray()
    }

    /** Decodes a picked image upright (EXIF rotation applied) as a software bitmap. */
    fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
        }
    }.getOrNull()?.let { limit(it, 2400) }
}
