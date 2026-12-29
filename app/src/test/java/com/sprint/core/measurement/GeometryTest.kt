package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    @Test
    fun `signedSide changes sign across gate`() {
        val gate = Gate(Point(100f, 0f), Point(100f, 200f))

        assertEquals(20000f, signedSide(gate, Point(0f, 100f)), 0.0001f)
        assertEquals(-20000f, signedSide(gate, Point(200f, 100f)), 0.0001f)
    }
}
