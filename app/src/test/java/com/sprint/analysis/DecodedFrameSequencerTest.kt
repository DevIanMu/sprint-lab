package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DecodedFrameSequencerTest {
    @Test
    fun decodedFramesFollowPresentationOrderAndReceiveSequentialIndices() {
        val sequencer = DecodedFrameSequencer()

        assertEquals(0, sequencer.accept(0))
        assertEquals(1, sequencer.accept(33_334))
        assertThrows(IllegalArgumentException::class.java) { sequencer.accept(33_334) }
        assertThrows(IllegalArgumentException::class.java) { sequencer.accept(33_333) }
        assertEquals(2, sequencer.accept(66_668))
    }
}
