package app.tcgcollectiontracker.domain.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A point as fractions of an image (0..1). */
data class Pt(val x: Float, val y: Float)

/** A card's corners in a photo, as fractions of the photo: top-left, top-right, bottom-right, bottom-left. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val corners get() = listOf(tl, tr, br, bl)

    /** Area as a fraction of an image of [w] × [h] pixels... computed in pixels, then divided. */
    fun area(w: Float = 1f, h: Float = 1f): Float {
        val p = corners.map { Pt(it.x * w, it.y * h) }
        var s = 0f
        for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2f / (w * h)
    }

    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))
    }
}

/**
 * A plane-to-plane (perspective) mapping: maps points of an upright output rectangle to points
 * of the photo. Solved from four point pairs.
 */
class Homography private constructor(private val h: DoubleArray) {
    fun map(x: Double, y: Double): Pair<Double, Double> {
        val w = h[6] * x + h[7] * y + 1.0
        return Pair((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w)
    }

    companion object {
        /** The mapping that takes each of [from] to the matching point of [to]. */
        fun of(from: List<Pair<Double, Double>>, to: List<Pair<Double, Double>>): Homography? {
            require(from.size == 4 && to.size == 4)
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val (x, y) = from[i]; val (u, v) = to[i]
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            // Gaussian elimination with partial pivoting.
            for (c in 0 until 8) {
                val p = (c until 8).maxBy { abs(a[it][c]) }
                if (abs(a[p][c]) < 1e-12) return null
                val t = a[c]; a[c] = a[p]; a[p] = t
                for (r in 0 until 8) if (r != c) {
                    val f = a[r][c] / a[c][c]
                    if (f != 0.0) for (k in c..8) a[r][k] -= f * a[c][k]
                }
            }
            return Homography(DoubleArray(8) { a[it][8] / a[it][it] })
        }
    }
}

/**
 * Finds a card's outline in a photo, so the card can be straightened (perspective-corrected)
 * before its text is read and its picture compared. Works on a small grayscale copy: finds the
 * strongest long straight edges near each side (a small Hough transform per side) and takes the
 * outermost of them, which is the card's edge rather than a frame line inside the card.
 */
object CardDetector {
    /** Long side of the grayscale copy the search runs on. */
    const val WORK_SIZE = 360
    /** Sides are searched within ±this many degrees of upright. */
    private const val MAX_TILT = 22
    /** How far in from each side of the photo a card edge is looked for (fraction of the photo). */
    private const val SIDE_BAND = 0.42f

    /**
     * The card's corners in [gray] (fractions of it), or null when no convincing card outline was
     * found. [aspect] is the card's width / height.
     */
    fun find(gray: GrayImage, aspect: Float): Quad? {
        val w = gray.width; val h = gray.height
        val img = blur(blur(gray))
        val gx = FloatArray(w * h); val gy = FloatArray(w * h); val mag = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val sx = (img[i - w + 1] + 2 * img[i + 1] + img[i + w + 1]) - (img[i - w - 1] + 2 * img[i - 1] + img[i + w - 1])
            val sy = (img[i + w - 1] + 2 * img[i + w] + img[i + w + 1]) - (img[i - w - 1] + 2 * img[i - w] + img[i - w + 1])
            gx[i] = sx; gy[i] = sy; mag[i] = sqrt(sx * sx + sy * sy)
        }
        val threshold = max(MIN_EDGE, percentile(mag, 0.80f))
        val edges = ArrayList<Edge>()
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            if (mag[i] >= threshold) edges += Edge(x.toFloat(), y.toFloat(), atan2(gy[i], gx[i]))
        }
        if (edges.size < 50) return null

        val top = side(edges, w, h, Side.TOP) ?: return null
        val bottom = side(edges, w, h, Side.BOTTOM) ?: return null
        val left = side(edges, w, h, Side.LEFT) ?: return null
        val right = side(edges, w, h, Side.RIGHT) ?: return null
        val sides = listOf(top, bottom, left, right)
        // The card fills the photo: nothing to straighten.
        if (sides.all { it.atBorder }) return Quad.FULL
        // The card runs off some sides of the photo but not others, or its edge there is too faint
        // to tell from the frame lines inside it: not sure enough to straighten.
        if (sides.any { it.atBorder }) return null
        val tl = intersect(top, left) ?: return null
        val tr = intersect(top, right) ?: return null
        val br = intersect(bottom, right) ?: return null
        val bl = intersect(bottom, left) ?: return null
        // Pixel (x, y) covers x..x+1: its centre is half a pixel in.
        fun pt(p: Pair<Float, Float>) = Pt((p.first + 0.5f) / w, (p.second + 0.5f) / h)
        val quad = Quad(pt(tl), pt(tr), pt(br), pt(bl))
        return quad.takeIf { plausible(it, w.toFloat(), h.toFloat(), aspect) }
    }

    /** Output size, in pixels, of the straightened card found as [quad] in an image of [w] × [h]. */
    fun outputSize(quad: Quad, w: Int, h: Int, aspect: Float, maxSide: Int): Pair<Int, Int> {
        fun len(a: Pt, b: Pt) = hypot((a.x - b.x) * w, (a.y - b.y) * h)
        val height = (len(quad.tl, quad.bl) + len(quad.tr, quad.br)) / 2f
        val width = (len(quad.tl, quad.tr) + len(quad.bl, quad.br)) / 2f
        // Keep the larger of the two measured sizes, so detail is not thrown away.
        var outH = max(height, width / aspect)
        if (outH > maxSide) outH = maxSide.toFloat()
        val outW = outH * aspect
        return Pair(outW.roundToInt().coerceAtLeast(1), outH.roundToInt().coerceAtLeast(1))
    }

    /** True when [quad] is within [tolerance] (fraction of the image) of the whole image. */
    fun isWholeImage(quad: Quad, tolerance: Float = 0.06f): Boolean =
        quad.corners.zip(Quad.FULL.corners).all { (a, b) -> abs(a.x - b.x) <= tolerance && abs(a.y - b.y) <= tolerance }

    private enum class Side(val horizontal: Boolean, val outerIsLow: Boolean) {
        TOP(true, true), BOTTOM(true, false), LEFT(false, true), RIGHT(false, false)
    }

    private class Edge(val x: Float, val y: Float, val angle: Float)

    /** A line x·cos(θ) + y·sin(θ) = ρ. */
    private data class Line(val theta: Double, val rho: Double, val atBorder: Boolean = false)

    private fun side(edges: List<Edge>, w: Int, h: Int, side: Side): Line? {
        // Normal direction of this side's line: 90° for top/bottom, 0° for left/right. For these
        // angles ρ grows away from the top-left corner, so "outer" is the lowest ρ on the top and
        // left sides and the highest on the bottom and right.
        val thetas = (-MAX_TILT..MAX_TILT).map { (it + if (side.horizontal) 90 else 0) * PI / 180 }
        val cs = thetas.map(::cos); val sn = thetas.map(::sin)
        val band = if (side.horizontal) h * SIDE_BAND else w * SIDE_BAND
        val maxRho = hypot(w.toDouble(), h.toDouble()).toInt() + 2
        val acc = Array(thetas.size) { IntArray(2 * maxRho + 1) }
        for (e in edges) {
            val inBand = when (side) {
                Side.TOP -> e.y < band
                Side.BOTTOM -> e.y > h - band
                Side.LEFT -> e.x < band
                Side.RIGHT -> e.x > w - band
            }
            if (!inBand) continue
            for (ti in thetas.indices) {
                // Only edges whose gradient runs across the line vote (a straight edge, not texture).
                if (abs(cos(e.angle - thetas[ti])) < 0.92) continue
                val rho = (e.x * cs[ti] + e.y * sn[ti]).roundToInt()
                acc[ti][rho + maxRho]++
            }
        }
        // Smooth over ±1 in ρ so a slightly bent or blurred edge still counts as one line.
        val votes = Array(thetas.size) { ti ->
            val a = acc[ti]
            IntArray(a.size) { r -> a[r] + (if (r > 0) a[r - 1] else 0) + (if (r < a.size - 1) a[r + 1] else 0) }
        }
        var top = 0; var topT = 0
        for (ti in thetas.indices) for (v in votes[ti]) if (v > top) { top = v; topT = ti }
        val sideLength = if (side.horizontal) w else h
        if (top < sideLength * MIN_SUPPORT) return null
        // The card's edge is parallel to the strongest line (a frame line or the edge itself):
        // look only at angles close to it, then take the outermost strong peak.
        val near = (topT - 3..topT + 3).filter { it in thetas.indices }
        val best = IntArray(2 * maxRho + 1); val bestT = IntArray(2 * maxRho + 1) { topT }
        for (ti in near) for (r in best.indices) if (votes[ti][r] > best[r]) { best[r] = votes[ti][r]; bestT[r] = ti }
        val strong = best.indices.filter { r ->
            best[r] >= top * PEAK_SHARE && best[r] >= sideLength * MIN_SUPPORT &&
                (r == 0 || best[r] >= best[r - 1]) && (r == best.size - 1 || best[r] > best[r + 1])
        }
        if (strong.isEmpty()) return null
        // Lines right at the photo's border: the card reaches (or runs past) this side of the
        // photo, and what was found are lines inside the card's own border. Use the photo's edge.
        val across = if (side.horizontal) h else w
        val zone = across * EDGE_ZONE
        val atBorder = best.indices.any { r ->
            if (best[r] < top * EDGE_SHARE) return@any false
            // Where the line crosses the middle of the photo, measured across this side.
            val t = thetas[bestT[r]]; val rho = (r - maxRho).toDouble()
            val pos = if (side.horizontal) (rho - w / 2.0 * cos(t)) / sin(t) else (rho - h / 2.0 * sin(t)) / cos(t)
            if (side.outerIsLow) pos < zone else pos > across - zone
        }
        if (atBorder) {
            val theta = if (side.horizontal) PI / 2 else 0.0
            val rho = if (side.outerIsLow) -0.5 else across - 0.5
            return Line(theta, rho, atBorder = true)
        }
        val r = if (side.outerIsLow) strong.first() else strong.last()
        return refine(edges, Line(thetas[bestT[r]], (r - maxRho).toDouble()))
    }

    /**
     * The voting grid is coarse (1°, 1 pixel): fit the line again through the edge pixels that lie
     * on it (a total least squares fit), twice, for an accurate angle and position.
     */
    private fun refine(edges: List<Edge>, start: Line): Line {
        var line = start
        repeat(2) {
            val c = cos(line.theta); val s = sin(line.theta)
            var n = 0; var mx = 0.0; var my = 0.0
            val on = edges.filter { e ->
                abs(e.x * c + e.y * s - line.rho) <= 2.5 && abs(cos(e.angle - line.theta)) >= 0.92
            }
            if (on.size < 10) return line
            for (e in on) { mx += e.x; my += e.y; n++ }
            mx /= n; my /= n
            var sxx = 0.0; var syy = 0.0; var sxy = 0.0
            for (e in on) { val dx = e.x - mx; val dy = e.y - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
            // The line's normal is the direction of least spread.
            val angle = 0.5 * atan2(2 * sxy, sxx - syy) + PI / 2
            // Keep the normal pointing the same way as before, so ρ keeps its meaning.
            val theta = if (cos(angle - line.theta) < 0) angle + PI else angle
            line = Line(theta, mx * cos(theta) + my * sin(theta))
        }
        return line
    }

    private fun intersect(a: Line, b: Line): Pair<Float, Float>? {
        val ca = cos(a.theta); val sa = sin(a.theta); val cb = cos(b.theta); val sb = sin(b.theta)
        val det = ca * sb - sa * cb
        if (abs(det) < 1e-6) return null
        val x = (a.rho * sb - b.rho * sa) / det
        val y = (ca * b.rho - cb * a.rho) / det
        return Pair(x.toFloat(), y.toFloat())
    }

    private fun plausible(q: Quad, w: Float, h: Float, aspect: Float): Boolean {
        // Corners inside the photo (with a little slack for a corner just outside the frame).
        if (q.corners.any { it.x < -0.04f || it.x > 1.04f || it.y < -0.04f || it.y > 1.04f }) return false
        if (q.area(w, h) < MIN_AREA) return false
        // Convex, in order.
        val p = q.corners.map { Pt(it.x * w, it.y * h) }
        var sign = 0
        for (i in 0 until 4) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        fun len(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)
        val top = len(p[0], p[1]); val bottom = len(p[3], p[2]); val left = len(p[0], p[3]); val right = len(p[1], p[2])
        if (min(top, bottom) / max(top, bottom) < 0.6f || min(left, right) / max(left, right) < 0.6f) return false
        val a = ((top + bottom) / 2f) / ((left + right) / 2f)
        return a in aspect * 0.85f..aspect * 1.15f
    }

    private fun blur(g: GrayImage): GrayImage {
        val w = g.width; val h = g.height; val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f; var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy
                if (xx in 0 until w && yy in 0 until h) { s += g[xx, yy]; n++ }
            }
            out[y * w + x] = s / n
        }
        return GrayImage(w, h, out)
    }

    private operator fun GrayImage.get(i: Int) = pixels[i]

    private fun percentile(a: FloatArray, p: Float): Float {
        val sorted = a.copyOf().also { it.sort() }
        return sorted[((sorted.size - 1) * p).toInt()]
    }

    private const val MIN_EDGE = 0.12f
    /** A side's line must be backed by edge pixels along this share of the photo's side. */
    private const val MIN_SUPPORT = 0.22f
    /** Lines with at least this share of the strongest line's votes count as candidates. */
    private const val PEAK_SHARE = 0.5f
    private const val MIN_AREA = 0.25f
    /** Within this share of the photo's side from its edge, a line counts as "at the border". */
    private const val EDGE_ZONE = 0.05f
    /** ...when it has at least this share of the strongest line's votes. */
    private const val EDGE_SHARE = 0.25f
}

/**
 * The card in this photo, straightened to an upright [aspect] image; this image itself when no
 * card outline was found, or when the card already fills the image.
 */
fun ScanImage.straightened(aspect: Float, maxSide: Int = 1600): ScanImage {
    val small = max(width, height).toFloat() / CardDetector.WORK_SIZE
    val gw = (width / small).roundToInt().coerceAtLeast(16)
    val gh = (height / small).roundToInt().coerceAtLeast(16)
    val quad = CardDetector.find(gray(gw, gh), aspect) ?: return this
    if (CardDetector.isWholeImage(quad)) return this
    val (w, h) = CardDetector.outputSize(quad, width, height, aspect, maxSide)
    return warp(quad, w, h)
}
