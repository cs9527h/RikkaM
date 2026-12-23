package me.rerere.rikkahub.ui.components.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4OcrOverlayGeometryTest {
    @Test
    fun mapsLetterboxedPortraitContainerToFittedImageRect() {
        val fit = rm4OcrFitRect(1080f, 1920f, 320, 180)!!
        assertEquals(0f, fit.left, 0.001f)
        assertEquals(1080f, fit.width, 0.001f)
        assertEquals(607.5f, fit.height, 0.001f)
        assertEquals(656.25f, fit.top, 0.001f)
        assertEquals(33.75f, fit.mapX(10f, 320), 0.01f)
        assertEquals(675.75f, fit.mapY(20f, 180), 0.01f)
        assertEquals(675f, fit.mapX(200f, 320), 0.01f)
        assertEquals(858.75f, fit.mapY(60f, 180), 0.01f)
    }

    @Test
    fun mapsPillarboxedLandscapeContainerToFittedImageRect() {
        val fit = rm4OcrFitRect(1200f, 600f, 180, 320)!!
        assertEquals(431.25f, fit.left, 0.001f)
        assertEquals(337.5f, fit.width, 0.001f)
        assertEquals(600f, fit.height, 0.001f)
        assertEquals(0f, fit.top, 0.001f)
        assertTrue(fit.mapX(180f, 180) <= 1200f)
        assertEquals(600f, fit.mapY(320f, 320), 0.001f)
    }

    @Test
    fun invalidDimensionsProduceNoOverlayRect() {
        assertNull(rm4OcrFitRect(0f, 600f, 320, 180))
        assertNull(rm4OcrFitRect(1000f, 600f, 0, 180))
        assertNull(rm4OcrFitRect(1000f, 600f, 320, 0))
    }
}
