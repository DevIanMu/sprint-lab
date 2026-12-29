package com.sprint.ui.result

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.FakeRecordDao
import com.sprint.data.SprintRepository
import com.sprint.data.defaultGatePair
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultEvidenceMetadataTest {
    @Test
    fun `save persists real confidence suggested timestamps and frozen analysis evidence`() = runBlocking {
        val repo = SprintRepository(FakeRecordDao())
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val gates = defaultGatePair()
        val frozenJson = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "site-real",
                prepSeconds = 45,
                windowSeconds = 60,
                fps = 120,
                reason = "ManualStop",
                target = TestTarget.MaxSpeed,
                runUpMeters = 30.0,
                distanceMeters = 10.0,
                gates = gates,
                gatesVerified = true,
                siteName = "北区跑道",
            ),
        )
        repo.createDraft(protocol, id = "draft-ev", configSnapshotJson = frozenJson)
        val controller = ResultSaveController(repo)

        val outcome = controller.save(
            ResultSaveRequest(
                draftId = "draft-ev",
                protocol = protocol,
                videoPath = "/videos/draft-ev.mp4",
                configSnapshotJson = frozenJson,
                startUs = 1_020_000L,
                finishUs = 2_270_000L,
                reviewed = true,
                lowConfidence = true,
                candidateCount = 3,
                gatesVerified = true,
                confidence = 0.72,
                autoStartUs = 1_000_000L,
                autoFinishUs = 2_200_000L,
                selectedTrackId = 42L,
                actualFps = 119.5,
                qualityWarnings = listOf("髋部短时遮挡"),
            ),
        )

        assertTrue(outcome is ResultSaveOutcome.Success)
        val saved = (outcome as ResultSaveOutcome.Success).record
        assertEquals(0.72, saved.confidence ?: 0.0, 0.0001)
        assertEquals(1_000_000L, saved.autoStartUs)
        assertEquals(2_200_000L, saved.autoFinishUs)
        val snapshot = DraftConfigSnapshotCodec.decode(saved.configSnapshotJson)!!
        assertEquals(42L, snapshot.selectedTrackId)
        assertEquals(119.5, snapshot.actualFps ?: 0.0, 0.001)
        assertEquals(listOf("髋部短时遮挡"), snapshot.qualityWarnings)
        assertEquals("北区跑道", snapshot.siteName)
        assertEquals(gates, snapshot.gates)
    }
}
