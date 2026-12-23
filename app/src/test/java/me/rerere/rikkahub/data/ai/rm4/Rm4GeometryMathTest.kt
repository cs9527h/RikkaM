package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class Rm4GeometryMathTest {
    @Test
    fun triangleAreaPerimeterAnglesAndSignedOrientation() {
        val ccw = listOf(0.0 to 0.0, 4.0 to 0.0, 0.0 to 3.0)
        assertEquals(6.0, Rm4GeometryMath.area(ccw), 1e-12)
        assertEquals(12.0, Rm4GeometryMath.signedArea(ccw), 1e-12)
        assertEquals(-12.0, Rm4GeometryMath.signedArea(ccw.reversed()), 1e-12)
        assertEquals(12.0, Rm4GeometryMath.perimeter(ccw), 1e-12)
        assertEquals(listOf(4.0, 5.0, 3.0), Rm4GeometryMath.edgeLengths(ccw))
        assertEquals(90.0, Rm4GeometryMath.angleAtDegrees(ccw, 0)!!, 1e-9)
        val angleAt1 = Rm4GeometryMath.angleAtDegrees(ccw, 1)!!
        assertEquals(Math.toDegrees(kotlin.math.atan(3.0 / 4.0)), angleAt1, 1e-9)
        assertEquals(180.0, Rm4GeometryMath.angleAtDegrees(ccw, 0)!! + Rm4GeometryMath.angleAtDegrees(ccw, 1)!! + Rm4GeometryMath.angleAtDegrees(ccw, 2)!!, 1e-9)
    }

    @Test
    fun degenerateInputsAndScreenMappingAreHandled() {
        assertEquals(0.0, Rm4GeometryMath.area(listOf(0.0 to 0.0, 1.0 to 1.0)), 0.0)
        assertEquals(2.0 * sqrt(2.0), Rm4GeometryMath.perimeter(listOf(0.0 to 0.0, 1.0 to 1.0, 2.0 to 2.0), closed = false), 1e-12)
        assertEquals(4.0 * sqrt(2.0), Rm4GeometryMath.perimeter(listOf(0.0 to 0.0, 1.0 to 1.0, 2.0 to 2.0), closed = true), 1e-12)
        assertEquals(180.0, Rm4GeometryMath.angleAtDegrees(listOf(0.0 to 0.0, 1.0 to 0.0, 2.0 to 0.0), 1)!!, 1e-9)
        assertNull(Rm4GeometryMath.angleAtDegrees(listOf(0.0 to 0.0, 0.0 to 0.0, 1.0 to 0.0), 0))
        assertTrue(Rm4GeometryMath.edgeLengths(listOf(1.0 to 1.0)).isEmpty())
        // Square viewport [-1,1] x [-1,1]: top-left pixel maps to (-1, 1), center to (0, 0).
        val topLeft = Rm4GeometryMath.screenToData(0f, 0f, 200f, 200f, -1.0 to 1.0, -1.0 to 1.0)
        assertNotNull(topLeft)
        assertEquals(-1.0, topLeft!!.first, 1e-6); assertEquals(1.0, topLeft.second, 1e-6)
        val center = Rm4GeometryMath.screenToData(100f, 100f, 200f, 200f, -1.0 to 1.0, -1.0 to 1.0)!!
        assertEquals(0.0, center.first, 1e-6); assertEquals(0.0, center.second, 1e-6)
        assertNull(Rm4GeometryMath.screenToData(300f, 100f, 200f, 200f, -1.0 to 1.0, -1.0 to 1.0))
        assertNull(Rm4GeometryMath.screenToData(100f, 100f, 0f, 200f, -1.0 to 1.0, -1.0 to 1.0))
    }
}
