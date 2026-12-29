package com.sprint.ui.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFrameBindingTest {
    @Test
    fun `begin request invalidates old frame immediately and stale completion ignored`() {
        val binding = ReviewFrameBindingState(initialFrame = 5L)
        assertTrue(binding.completeRequest(5L, 1_000_000L, success = true))
        assertTrue(binding.isFrameReady)

        binding.beginRequest(6L)
        assertEquals(6L, binding.requestedFrame)
        assertNull(binding.displayedFrame)
        assertFalse(binding.isFrameReady)
        assertFalse(binding.canBindFrameActions)
        assertFalse(binding.shouldShowHipOverlay)

        val acceptedStale = binding.completeRequest(5L, 1_000_000L, success = true)
        assertFalse(acceptedStale)
        assertFalse(binding.isFrameReady)
        assertNull(binding.displayedFrame)
    }

    @Test
    fun `load failure leaves no displayed frame and disables hip and start finish binding`() {
        val binding = ReviewFrameBindingState(initialFrame = 1L)
        assertFalse(binding.isFrameReady)
        assertTrue(binding.completeRequest(1L, 10_000L, success = true))
        assertTrue(binding.isFrameReady)

        binding.beginRequest(2L)
        assertTrue(binding.completeRequest(2L, null, success = false))
        assertNull(binding.displayedFrame)
        assertNull(binding.displayedTimestampUs)
        assertFalse(binding.isLoading)
        assertFalse(binding.isFrameReady)
        assertFalse(binding.canBindFrameActions)
        assertFalse(binding.shouldShowHipOverlay)
    }
}
