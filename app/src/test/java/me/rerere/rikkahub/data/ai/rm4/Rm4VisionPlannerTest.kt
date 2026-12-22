package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4VisionPlannerTest {
    @Test
    fun `adaptive target respects edge and pixel budget while preserving aspect`() {
        assertEquals(Rm4ImageSize(2048, 1536), Rm4VisionPlanner.adaptiveTarget(4000, 3000))
        assertEquals(Rm4ImageSize(1000, 500), Rm4VisionPlanner.adaptiveTarget(1000, 500))
        assertNull(Rm4VisionPlanner.adaptiveTarget(0, 100))
        val huge = Rm4VisionPlanner.adaptiveTarget(12000, 9000, maxEdge = 8000, maxPixels = 4_000_000)!!
        assertTrue(huge.width.toLong() * huge.height <= 4_000_000)
        assertTrue(huge.width <= 8000 && huge.height <= 8000)
        val ratio = huge.width.toDouble() / huge.height
        assertEquals(12000.0 / 9000.0, ratio, 0.01)
        // 极端小图不被放大
        assertEquals(Rm4ImageSize(32, 16), Rm4VisionPlanner.adaptiveTarget(32, 16))
    }

    @Test
    fun `long screenshot splitting covers full height with overlap and bounded segment count`() {
        assertFalse(Rm4VisionPlanner.shouldSegment(1080, 2000))
        assertTrue(Rm4VisionPlanner.shouldSegment(1080, 6000))
        val regions = Rm4VisionPlanner.segmentLongScreenshot(1080, 6000)
        assertTrue(regions.size in 2..Rm4VisionPlanner.MAX_SEGMENTS)
        assertEquals(0, regions.first().y)
        assertEquals(6000, regions.last().bottom)
        assertEquals(1080, regions.first().width)
        regions.zipWithNext().forEach { (a, b) ->
            assertTrue("segments should overlap", b.y <= a.bottom)
            assertTrue("gap-free coverage", b.y <= a.bottom)
            assertTrue(b.overlapWithPrevious > 0)
            assertTrue(b.y > a.y)
        }
        assertEquals(0, regions.first().overlapWithPrevious)

        val extreme = Rm4VisionPlanner.segmentLongScreenshot(720, 30000)
        assertTrue(extreme.size <= Rm4VisionPlanner.MAX_SEGMENTS)
        assertEquals(30000, extreme.last().bottom)
        assertTrue(extreme.zipWithNext().all { (a, b) -> b.y <= a.bottom })
    }

    @Test
    fun `normal screenshot is returned as single region`() {
        val regions = Rm4VisionPlanner.segmentLongScreenshot(1200, 1600)
        assertEquals(1, regions.size)
        assertEquals(Rm4ImageRegion(0, 0, 0, 1200, 1600), regions.single())
    }

    @Test
    fun `normalized crop clamps coordinates and rejects degenerate regions`() {
        val region = Rm4VisionPlanner.normalizedRegion(1000, 2000, 0.8f, 0.7f, 0.1f, -0.5f)
        assertNotNull(region)
        assertEquals(100, region!!.x)
        assertEquals(0, region.y)
        assertEquals(700, region.width)
        assertEquals(1400, region.height)
        assertNull(Rm4VisionPlanner.normalizedRegion(1000, 2000, 0.5f, 0.5f, 0.5001f, 0.5001f))
        assertNull(Rm4VisionPlanner.normalizedRegion(0, 2000, 0f, 0f, 1f, 1f))
    }

    @Test
    fun `ocr confidence labels communicate uncertainty`() {
        assertEquals("高置信度", Rm4VisionPlanner.confidenceLabel("HIGH"))
        assertTrue(Rm4VisionPlanner.confidenceLabel("low").contains("核对"))
        assertTrue(Rm4VisionPlanner.confidenceLabel("medium").contains("中置信度"))
    }

    @Test
    fun `multi image labels identify order size and bounded refs`() {
        val label = Rm4VisionPlanner.imageContextLabel(2, 4, 1600, 900)
        assertTrue(label.contains("图片 2/4"))
        assertTrue(label.contains("1600x900"))
        assertTrue(label.contains("第 2 张图"))
        val long = Rm4VisionPlanner.imageContextLabel(1, 2, 1080, 9000, longScreenshot = true)
        assertTrue(long.contains("长截图"))
        assertTrue(long.contains("重叠"))
        assertEquals(
            listOf("file:///c", "file:///d"),
            Rm4VisionPlanner.boundedImageRefs(
                listOf("file:///a", "file:///b", "file:///a", "file:///c", "file:///d"),
                max = 2,
            ),
        )
    }
}