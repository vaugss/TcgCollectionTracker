package app.tcgcollectiontracker.feature.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun `a sideways photo is not cropped with the preview's guide`() {
        assertTrue(ScanGeometry.sameOrientation(3000, 4000, 1080f, 2200f))
        assertTrue(ScanGeometry.sameOrientation(4000, 3000, 2200f, 1080f))
        assertFalse(ScanGeometry.sameOrientation(4000, 3000, 1080f, 2200f))
        assertFalse(ScanGeometry.sameOrientation(3000, 4000, 2200f, 1080f))
    }

    @Test fun `same aspect maps by plain scaling`() {
        val img = ScanGeometry.viewToImage(Box(100f, 200f, 300f, 400f), 1000f, 2000f, 500, 1000)
        assertEquals(IntBox(50, 100, 150, 200), img)
    }
}
