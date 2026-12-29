package com.sprint.analysis

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderedImageTest {
    @Test
    fun nullRenderedImageFailsWithPresentationTimestamp() {
        val timestampUs = 123_456L

        val failure = assertThrows(IllegalStateException::class.java) {
            requireDecodedImage(null, timestampUs)
        }

        assertTrue(failure.message.orEmpty().contains(timestampUs.toString()))
    }
}
