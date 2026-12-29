package com.sprint.data

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.ui.analysis.shouldProceedWithCalibratedConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftConfigRevisionConsistencyTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val oldGates = GatePair(
        start = Gate(Point(0.25f, 0.85f), Point(0.25f, 0.15f)),
        finish = Gate(Point(0.65f, 0.85f), Point(0.65f, 0.15f)),
    )
    private val newGates = GatePair(
        start = Gate(Point(0.35f, 0.85f), Point(0.35f, 0.15f)),
        finish = Gate(Point(0.80f, 0.85f), Point(0.80f, 0.15f)),
    )

    private fun snapshotJson(gates: GatePair, updatedAt: Long) = DraftConfigSnapshotCodec.encode(
        DraftConfigSnapshot(
            siteId = "s1", prepSeconds = 60, windowSeconds = 60, fps = 60, reason = "ManualStop",
            target = TestTarget.MaxSpeed, runUpMeters = 30.0, distanceMeters = 10.0,
            gates = gates, runUpCm = 3000, distanceMm = 10000, gatesVerified = true,
            updatedAtEpochMs = updatedAt,
        ),
    )

    private fun draftWith(json: String) = RecordEntity(
        id = "d-rev", status = RecordStatus.DRAFT, createdAtEpochMs = 1L,
        target = TestTarget.MaxSpeed.name, runUpCm = 3000, distanceMm = 10000,
        videoUri = "/v/d-rev.mp4", startUs = null, finishUs = null, speedMps = null,
        reviewed = false, candidateCount = 0, configSnapshotJson = json,
    )

    @Test
    fun `newer verified sidecar wins over older verified DB snapshot on recovery`() {
        val draft = draftWith(snapshotJson(oldGates, 1000L))
        val resolved = resolveDraftMeasurement(
            draft = draft,
            templates = emptyList(),
            fallbackSite = null,
            sidecarConfigJson = snapshotJson(newGates, 2000L),
        )
        assertTrue(resolved != null)
        assertEquals(newGates, resolved!!.gates)
        assertTrue(resolved.gatesVerified)
    }

    @Test
    fun `older sidecar never overrides newer DB snapshot and ties are deterministic`() {
        val draft = draftWith(snapshotJson(oldGates, 2000L))
        val staleSidecar = resolveDraftMeasurement(
            draft = draft,
            templates = emptyList(),
            fallbackSite = null,
            sidecarConfigJson = snapshotJson(newGates, 1000L),
        )
        assertEquals(oldGates, staleSidecar?.gates)

        val tie = resolveDraftMeasurement(
            draft = draft,
            templates = emptyList(),
            fallbackSite = null,
            sidecarConfigJson = snapshotJson(newGates, 2000L),
        )
        assertEquals(oldGates, tie?.gates)
    }

    @Test
    fun `proceed decision requires DB sync when DB draft row exists`() {
        assertFalse(shouldProceedWithCalibratedConfig(dbRowExisted = true, sidecarWritten = true, dbSnapshotSynced = false))
        assertTrue(shouldProceedWithCalibratedConfig(dbRowExisted = true, sidecarWritten = true, dbSnapshotSynced = true))
        assertFalse(shouldProceedWithCalibratedConfig(dbRowExisted = false, sidecarWritten = false, dbSnapshotSynced = false))
        assertTrue(shouldProceedWithCalibratedConfig(dbRowExisted = false, sidecarWritten = true, dbSnapshotSynced = false))
    }

    @Test
    fun `sidecar written but DB update fails stops analysis yet recovery still picks newest consistent snapshot`() = runBlocking {
        val dir = tempFolder.newFolder("rev-configs")
        val store = FileDraftMeasurementConfigStore(dir)
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val oldJson = snapshotJson(oldGates, 1000L)
        repo.createDraft(ProtocolKeyHolder.protocol, id = "d-rev", configSnapshotJson = oldJson)

        val updatedResolved = applyGateCalibrationToMeasurement(
            requireNotNull(resolveDraftMeasurement(repo.byId("d-rev"), emptyList(), null)),
            newGates,
            frameLoaded = true,
            nowEpochMs = 2000L,
        )!!
        val sidecarOk = store.write("d-rev", updatedResolved.configSnapshotJson)
        dao.failConfigUpdate = true
        val dbAfter = repo.updateDraftConfigSnapshot("d-rev", updatedResolved.configSnapshotJson)
        val dbSynced = dbAfter?.configSnapshotJson == updatedResolved.configSnapshotJson

        assertFalse(shouldProceedWithCalibratedConfig(dbRowExisted = true, sidecarWritten = sidecarOk, dbSnapshotSynced = dbSynced))

        val recovered = resolveDraftMeasurement(
            draft = repo.byId("d-rev"),
            templates = emptyList(),
            fallbackSite = null,
            sidecarConfigJson = store.read("d-rev"),
        )
        assertEquals("recovery must not silently fall back to stale DB gates", newGates, recovered?.gates)
        assertEquals(oldJson, repo.byId("d-rev")?.configSnapshotJson)
    }

    private object ProtocolKeyHolder {
        val protocol = com.sprint.core.measurement.ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
    }
}
