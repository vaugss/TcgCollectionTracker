package app.cardvault.feature.scan

import kotlin.math.max
import kotlin.math.roundToInt

enum class ScanMode { SINGLE, BINDER }

/** Pockets on a binder page, [cols] across and [rows] down. */
enum class BinderGrid(val cols: Int, val rows: Int) {
    G2X2(2, 2), G3X3(3, 3), G4X3(4, 3);

    val label: String get() = "${cols}×$rows"
}

/** A rectangle in pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

object ScanGeometry {
    /** Card proportions (63 × 88 mm), the same for Magic, Pokémon, Lorcana and Flesh and Blood. */
    const val CARD_ASPECT = 63f / 88f

    /** Width / height of the guide: one card, or a page of [grid] cards. */
    fun guideAspect(mode: ScanMode, grid: BinderGrid): Float = when (mode) {
        ScanMode.SINGLE -> CARD_ASPECT
        ScanMode.BINDER -> grid.cols * 63f / (grid.rows * 88f)
    }

    /**
     * The guide rectangle in a view of [viewW] × [viewH]: as large as fits in 86% of the width
     * and 70% of the height, centred slightly above the middle to leave room for the controls.
     */
    fun guideBox(viewW: Float, viewH: Float, aspect: Float): Box {
        var w = viewW * 0.86f
        var h = w / aspect
        val maxH = viewH * 0.70f
        if (h > maxH) { h = maxH; w = h * aspect }
        val cx = viewW / 2f
        val cy = viewH * 0.46f
        return Box(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /**
     * Maps a rectangle on a preview that shows the image scaled to fill the view and centred
     * (PreviewView's FILL_CENTER) to pixel coordinates in that upright image, clamped to it.
     */
    fun viewToImage(box: Box, viewW: Float, viewH: Float, imageW: Int, imageH: Int): IntBox {
        val scale = max(viewW / imageW, viewH / imageH)
        val offX = (viewW - imageW * scale) / 2f
        val offY = (viewH - imageH * scale) / 2f
        fun x(v: Float) = ((v - offX) / scale).roundToInt().coerceIn(0, imageW)
        fun y(v: Float) = ((v - offY) / scale).roundToInt().coerceIn(0, imageH)
        return IntBox(x(box.left), y(box.top), x(box.right), y(box.bottom))
    }

    /** [box] grown by [by] × its size on every side. */
    fun expand(box: Box, by: Float): Box {
        val dx = box.width * by; val dy = box.height * by
        return Box(box.left - dx, box.top - dy, box.right + dx, box.bottom + dy)
    }

    /** Splits a page of [width] × [height] pixels into the pockets of [grid], row by row. */
    fun pockets(width: Int, height: Int, grid: BinderGrid): List<IntBox> = buildList {
        for (r in 0 until grid.rows) for (c in 0 until grid.cols) {
            add(
                IntBox(
                    left = c * width / grid.cols,
                    top = r * height / grid.rows,
                    right = (c + 1) * width / grid.cols,
                    bottom = (r + 1) * height / grid.rows,
                )
            )
        }
    }
}

data class IntBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    fun offset(dx: Int, dy: Int) = IntBox(left + dx, top + dy, right + dx, bottom + dy)
}
