package com.sprint.ui.review

import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReReviewTest {
    private fun record(
        status: String = RecordStatus.CONFIRMED,
        gatesVerified: Boolean = true,
        withGates: Boolean = true,
    ): RecordEntity {
        val gates = if (withGates) {
            GatePair(Gate(Point(0.2f, 0.8f), Point(0.2f, 0.2f)), Gate(Point(0.8f, 0.8f), Point(0.8f, 0.2f)))
        } else null
        val snap = DraftConfigSnapshot(
            siteId = "imported_video",
            prepSeconds = 60,
            windowSeconds = 60,
            fps = 30,
            reason = "ImportedVideo",
            target = TestTarget.MaxSpeed,
            runUpMeters = 30.0,
            distanceMeters = 5.0,
            runUpCm = 3000,
            distanceMm = 5000,
            gates = gates,
            gatesVerified = gatesVerified,
            selectedTrackId = 42L,
        )
        return RecordEntity(
            id = "rec-1",
            status = status,
            createdAtEpochMs = 1_700_000_000_000L,
            target = TestTarget.MaxSpeed.name,
            runUpCm = 3000,
            distanceMm = 5000,
            videoUri = "/videos/rec-1.mp4",
            startUs = 1_000_000L,
            finishUs = 1_500_000L,
            speedMps = 10.0,
            reviewed = true,
            candidateCount = 3,
            configSnapshotJson = DraftConfigSnapshotCodec.encode(snap),
            autoStartUs = 990_000L,
            autoFinishUs = 1_490_000L,
        )
    }

    @Test
    fun `reReviewDestinationForRecord maps confirmed record fields and staged override`() {
        val dest = reReviewDestinationForRecord(
            record(),
            videoPath = "/staging/new.mp4",
            stagedVideoPath = "/staging/new.mp4",
            currentFrame = 12L,
            currentFrameUs = 400_000L,
        )
        assertNotNull(dest)
        assertEquals("rec-1", dest!!.reReviewRecordId)
        assertEquals("rec-1", dest.draftId)
        assertEquals("/staging/new.mp4", dest.videoPath)
        assertEquals("/staging/new.mp4", dest.reReviewStagedVideoPath)
        assertEquals(1_000_000L, dest.startUs)
        assertEquals(1_500_000L, dest.finishUs)
        assertEquals(990_000L, dest.suggestedStartUs)
        assertEquals(1_490_000L, dest.suggestedFinishUs)
        assertEquals(12L, dest.currentFrame)
        assertEquals(400_000L, dest.currentFrameUs)
        assertFalse(dest.lowConfidence)
        assertEquals(3, dest.candidateCount)
        assertEquals(42L, dest.trackId)
        assertNotNull(dest.frozenConfigJson)
    }

    @Test
    fun `reReviewDestinationForRecord rejects unconfirmed or unverified gates`() {
        assertNull(reReviewDestinationForRecord(record(status = RecordStatus.DRAFT)))
        assertNull(reReviewDestinationForRecord(record(status = RecordStatus.INCOMPLETE)))
        assertNull(reReviewDestinationForRecord(record(gatesVerified = false)))
        assertNull(reReviewDestinationForRecord(record(withGates = false)))
    }

    @Test
    fun `nearestFrameToTimestamp picks closest PTS and handles empty or null target`() {
        val timeline = listOf(
            FrameTime(frameIndex = 10L, timestampUs = 1_000_000L),
            FrameTime(frameIndex = 11L, timestampUs = 1_033_333L),
            FrameTime(frameIndex = 12L, timestampUs = 1_066_666L),
        )
        assertEquals(11L to 1_033_333L, nearestFrameToTimestamp(timeline, 1_030_000L))
        assertEquals(12L to 1_066_666L, nearestFrameToTimestamp(timeline, 1_060_000L))
        assertEquals(10L to 1_000_000L, nearestFrameToTimestamp(timeline, null))
        assertEquals(0L to 500_000L, nearestFrameToTimestamp(emptyList(), 500_000L))
        assertTrue(nearestFrameToTimestamp(emptyList(), null).first == 0L)
    }
}
