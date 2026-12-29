package com.sprint.ui.result

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultEvidenceBindingTest {
    private val p1 = EvidenceParams("/v/1.mp4", 1_000L, 2_000L)
    private val p2 = EvidenceParams("/v/1.mp4", 1_200L, 2_200L)

    @Test
    fun `parameter change invalidates old screenshots immediately and stale decode rejected`() {
        val binding = ResultEvidenceBinding(p1)
        assertFalse(binding.matchesCurrent)
        assertTrue(binding.completeRequest(p1, true))
        assertTrue(binding.matchesCurrent)

        binding.beginRequest(p2)
        assertNull(binding.displayedParams)
        assertFalse(binding.matchesCurrent)
        assertTrue(binding.isLoading)

        assertFalse(binding.completeRequest(p1, true))
        assertNull(binding.displayedParams)
        assertTrue(binding.isLoading)

        assertTrue(binding.completeRequest(p2, true))
        assertEquals(p2, binding.displayedParams)
        assertTrue(binding.matchesCurrent)
    }

    @Test
    fun `failure leaves no displayed evidence even for previously displayed params`() {
        val binding = ResultEvidenceBinding(p1)
        assertTrue(binding.completeRequest(p1, true))

        val videoChanged = EvidenceParams("/v/2.mp4", 1_000L, 2_000L)
        binding.beginRequest(videoChanged)
        assertTrue(binding.completeRequest(videoChanged, false))
        assertFalse(binding.isLoading)
        assertNull(binding.displayedParams)
        assertFalse(binding.matchesCurrent)
    }
}
