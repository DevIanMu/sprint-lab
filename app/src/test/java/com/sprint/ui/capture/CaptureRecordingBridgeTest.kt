package com.sprint.ui.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureRecordingBridgeTest {
    @Test
    fun `first recording start failure closes controller and reprepares before successful retry`() {
        val events = mutableListOf<String>()
        var failStart = true
        var prepared = true
        val recovery = RecordingStartRecovery(
            closeController = {
                prepared = false
                events += "close"
            },
            prepare = {
                prepared = true
                events += "prepare"
            },
        )

        fun start(): Boolean {
            if (!prepared) return false
            return recovery.start {
                if (failStart) throw IllegalStateException("first start failed")
                events += "recording"
            }.isSuccess
        }

        assertFalse(start())
        assertEquals(listOf("close", "prepare"), events)
        assertTrue(prepared)

        failStart = false
        assertTrue(start())
        assertEquals(listOf("close", "prepare", "recording"), events)
    }
}
