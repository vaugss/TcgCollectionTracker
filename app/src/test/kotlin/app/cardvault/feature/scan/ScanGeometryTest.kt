package app.cardvault.feature.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanGeometryTest {
    @Test fun `card guide keeps card proportions and fits the view`() {
        val g = ScanGeometry.guideBox(1080f, 2200f, ScanGeometry.CARD_ASPECT)
        assertEquals(ScanGeometry.CARD_ASPECT, g.width / g.height, 0.001f)
        assertTrue(g.left >= 0 && g.right <= 1080 && g.top >= 0 && g.bottom <= 2200)
    }

    @Test fun `view rectangle maps to the centre-cropped image`() {
        // A 1200x1600 image filling a 1080x2200 view: scale 1.375, 270 px cut on each side.
        val box = Box(0f, 0f, 1080f, 2200f)
        val img = ScanGeometry.viewToImage(box, 1080f, 2200f, 1200, 1600)
        assertEquals(IntBox(207, 0, 993, 1600), img)
    }

    @Test fun `same aspect maps by plain scaling`() {
        val img = ScanGeometry.viewToImage(Box(100f, 200f, 300f, 400f), 1000f, 2000f, 500, 1000)
        assertEquals(IntBox(50, 100, 150, 200), img)
    }

    @Test fun `pages split into pockets row by row`() {
        val p = ScanGeometry.pockets(900, 1200, BinderGrid.G3X3)
        assertEquals(9, p.size)
        assertEquals(IntBox(0, 0, 300, 400), p[0])
        assertEquals(IntBox(300, 0, 600, 400), p[1])
        assertEquals(IntBox(600, 800, 900, 1200), p[8])
    }
}
