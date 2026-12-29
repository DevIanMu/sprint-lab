package com.sprint.ui.result

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultScreenStateTest {
    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
    private val result = SprintResult.fromDistance(10.0, 1_000_000L, 2_126_000L)

    private fun state(
        lowConfidence: Boolean = false,
        reviewed: Boolean = false,
        saving: Boolean = false,
        gatesVerified: Boolean = true,
    ) = ResultScreenState(
        draftId = "d1",
        videoPath = "/videos/d1.mp4",
        startUs = 1_000_000L,
        finishUs = 2_126_000L,
        result = result,
        protocol = protocol,
        runUpMeters = 30.0,
        distanceMeters = 10.0,
        reviewed = reviewed,
        lowConfidence = lowConfidence,
        candidateCount = 2,
        recentRecordSeconds = 1.15,
        recentDeltaSeconds = result.segmentSeconds - 1.15,
        bestBeforeSpeedMps = 8.5,
        saving = saving,
        gatesVerified = gatesVerified,
    )

    @Test
    fun `save enabled matrix respects confidence review and saving states`() {
        assertTrue(state(lowConfidence = false, reviewed = false).canSave)
        assertFalse(state(lowConfidence = true, reviewed = false).canSave)
        assertTrue(state(lowConfidence = true, reviewed = true).canSave)
        assertFalse(state(lowConfidence = false, reviewed = true, saving = true).canSave)
        assertFalse(state(lowConfidence = false, reviewed = true, gatesVerified = false).canSave)
    }

    @Test
    fun `recent delta formats direction and sign clearly`() {
        val text = ResultScreenState.formatRecentDelta(state().recentDeltaSeconds)
        assertTrue(text.contains("-0.024") || text.contains("-0.0240") || text.contains("0.024"))
        assertTrue(text.contains("快于上次"))
        assertEquals("暂无同协议最近一次正式成绩可比较", ResultScreenState.formatRecentDelta(null))
        assertTrue(ResultScreenState.formatRecentDelta(0.042).contains("+0.042") && ResultScreenState.formatRecentDelta(0.042).contains("慢于上次"))
    }
}
