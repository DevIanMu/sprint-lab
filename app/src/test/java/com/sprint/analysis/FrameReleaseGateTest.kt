package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameReleaseGateTest {
    @Test
    fun closeReleasesFrameOnlyOnce() {
        var releases = 0
        val gate = FrameReleaseGate { releases++ }

        gate.close()
        gate.close()

        assertEquals(1, releases)
    }
}
