package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region

/**
 * A photo of a card (or of a binder pocket), upright. The Android side wraps a Bitmap; tests use
 * plain pixel arrays. Regions are fractions of the image (0..1).
 */
interface ScanImage {
    val width: Int
    val height: Int
    fun crop(region: Region): ScanImage
    /** This image enlarged to at least [minWidth] pixels wide (small print reads better larger). */
    fun upscaled(minWidth: Int): ScanImage = this
    /** The image scaled to [w] × [h] as luminance values (0 = black, 1 = white), row by row. */
    fun gray(w: Int, h: Int): GrayImage
    /** The image scaled to [w] × [h] in colour (each channel 0..1), row by row. */
    fun rgb(w: Int, h: Int): RgbImage
    /**
     * The four-cornered area [quad] (fractions of this image) mapped onto an upright [w] × [h]
     * image: straightens a card photographed at an angle.
     */
    fun warp(quad: Quad, w: Int, h: Int): ScanImage
    /** This image turned a quarter turn clockwise: what was the left edge is now the top. */
    fun turnedClockwise(): ScanImage = warp(Quad(Pt(0f, 1f), Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f)), height, width)
}

class GrayImage(val width: Int, val height: Int, val pixels: FloatArray) {
    init { require(pixels.size == width * height) { "expected ${width * height} pixels, got ${pixels.size}" } }
    operator fun get(x: Int, y: Int): Float = pixels[y * width + x]
}

class RgbImage(val width: Int, val height: Int, val r: FloatArray, val g: FloatArray, val b: FloatArray) {
    init { require(r.size == width * height && g.size == r.size && b.size == r.size) }
}

/** One line of text found on a card, with where it is (fractions of the image). */
data class TextLine(val text: String, val box: Region) {
    val centerX get() = (box.left + box.right) / 2f
    val centerY get() = (box.top + box.bottom) / 2f
}

/** Reads printed text from a scan (ML Kit on Android). */
interface CardTextReader {
    suspend fun read(image: ScanImage): List<TextLine>
}
