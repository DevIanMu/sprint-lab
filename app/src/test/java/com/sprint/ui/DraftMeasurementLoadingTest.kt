package com.sprint.ui

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.DraftMeasurementConfigStore
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.SiteTemplate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftMeasurementLoadingTest {
    private val realGates = GatePair(
        start = Gate(Point(0.33f, 0.9f), Point(0.33f, 0.1f)),
        finish = Gate(Point(0.71f, 0.9f), Point(0.71f, 0.1f)),
    )

    private class MapConfigStore : DraftMeasurementConfigStore {
        val data = mutableMapOf<String, String>()
        override fun read(id: String): String? = data[id]
        override fun write(id: String, json: String): Boolean {
            data[id] = json
            return true
        }
    }

    @Test
    fun `loader waits for DB read and does not expose config while read incomplete`() = runBlocking {
        val draft = RecordEntity(
            id = "d-late",
            status = RecordStatus.DRAFT,
            createdAtEpochMs = 1L,
            target = TestTarget.MaxSpeed.name,
            runUpCm = 3500,
            distanceMm = 12000,
            videoUri = "/videos/d-late.mp4",
            startUs = null,
            finishUs = null,
            speedMps = null,
            reviewed = false,
            candidateCount = 0,
            configSnapshotJson = DraftConfigSnapshotCodec.encode(
                DraftConfigSnapshot(
                    siteId = "s1", prepSeconds = 60, windowSeconds = 60, fps = 60, reason = "ManualStop",
                    target = TestTarget.MaxSpeed, runUpMeters = 35.0, distanceMeters = 12.0,
                    gates = realGates, runUpCm = 3500, distanceMm = 12000, gatesVerified = true,
                ),
            ),
        )
        val gate = CompletableDeferred<Unit>()
        val store = MapConfigStore()
        val job = async(Dispatchers.Default) {
            loadDraftMeasurementConfig(
                draftId = "d-late",
                recoveryDraftId = null,
                videoPathHint = "/videos/d-late.mp4",
                siteIdHint = null,
                frozenConfigJson = null,
                templates = emptyList(),
                fallbackSite = null,
                readDraft = { gate.await(); draft },
                configStore = store,
            )
        }
        assertFalse(job.isCompleted)
        gate.complete(Unit)
        val loaded = job.await()
        assertTrue(loaded.resolved != null)
        assertTrue(loaded.resolved!!.gatesVerified)
        assertEquals(ProtocolKey(TestTarget.MaxSpeed, 3500, 12000), loaded.resolved!!.protocol)
    }

    @Test
    fun `missing DB row recovers from persisted sidecar snapshot and never uses template distance`() = runBlocking {
        val sidecar = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "s-orig", prepSeconds = 5, windowSeconds = 30, fps = 120, reason = "ManualStop",
                target = TestTarget.GeneralFlying, runUpMeters = 22.0, distanceMeters = 17.5,
                gates = realGates, runUpCm = 2200, distanceMm = 17500, gatesVerified = true,
            ),
        )
        val store = MapConfigStore().apply { data["rec-77"] = sidecar }
        val currentTemplate = SiteTemplate(id = "changed", name = "现模板", runUpMeters = 88.0, distanceMeters = 88.0)

        val loaded = loadDraftMeasurementConfig(
            draftId = null,
            recoveryDraftId = "rec-77",
            videoPathHint = "/videos/rec-77.mp4",
            siteIdHint = null,
            frozenConfigJson = null,
            templates = listOf(currentTemplate),
            fallbackSite = currentTemplate,
            readDraft = { null },
            configStore = store,
        )

        val resolved = loaded.resolved!!
        assertTrue(resolved.gatesVerified)
        assertEquals(ProtocolKey(TestTarget.GeneralFlying, 2200, 17500), resolved.protocol)
        assertEquals(17.5, resolved.distanceM, 0.0)
        assertEquals(realGates, resolved.gates)
        assertEquals("/videos/rec-77.mp4", loaded.videoPath)
    }

    @Test
    fun `frozen config for result and review wins over later template or draft snapshot changes`() = runBlocking {
        val frozen = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "s1", prepSeconds = 60, windowSeconds = 60, fps = 60, reason = "ManualStop",
                target = TestTarget.MaxSpeed, runUpMeters = 30.0, distanceMeters = 11.0,
                gates = realGates, runUpCm = 3000, distanceMm = 11000, gatesVerified = true,
            ),
        )
        val otherTemplate = SiteTemplate(id = "other", name = "改动模板", runUpMeters = 50.0, distanceMeters = 50.0)

        val loaded = loadDraftMeasurementConfig(
            draftId = "d1",
            recoveryDraftId = null,
            videoPathHint = "/v/d1.mp4",
            siteIdHint = null,
            frozenConfigJson = frozen,
            templates = listOf(otherTemplate),
            fallbackSite = otherTemplate,
            readDraft = { id -> null },
            configStore = MapConfigStore(),
        )
        assertEquals(ProtocolKey(TestTarget.MaxSpeed, 3000, 11000), loaded.resolved!!.protocol)
        assertEquals(realGates, loaded.resolved!!.gates)
    }

    @Test
    fun `nothing persisted and no template yields null resolved rather than default 10m or default gates`() = runBlocking {
        val loaded = loadDraftMeasurementConfig(
            draftId = null,
            recoveryDraftId = "missing",
            videoPathHint = "/v/missing.mp4",
            siteIdHint = null,
            frozenConfigJson = null,
            templates = emptyList(),
            fallbackSite = null,
            readDraft = { null },
            configStore = MapConfigStore(),
        )
        assertNull(loaded.resolved)
    }

    @Test
    fun `DB byId exception differs from missing row and blocks sidecar recovery bypass`() = runBlocking {
        val sidecarJson = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "s1", prepSeconds = 5, windowSeconds = 30, fps = 60, reason = "ManualStop",
                target = TestTarget.MaxSpeed, runUpMeters = 30.0, distanceMeters = 10.0,
                gates = realGates, runUpCm = 3000, distanceMm = 10000, gatesVerified = true,
            ),
        )
        val store = MapConfigStore().apply { data["d1"] = sidecarJson }

        val readFailed = loadDraftMeasurementConfig(
            draftId = "d1",
            recoveryDraftId = null,
            videoPathHint = "/v/d1.mp4",
            siteIdHint = null,
            frozenConfigJson = null,
            templates = emptyList(),
            fallbackSite = null,
            readDraft = { throw IllegalStateException("sqlite database locked") },
            configStore = store,
        )
        assertTrue("DB read exception must be surfaced via dbReadError", readFailed.dbReadError != null)
        assertNull("DB read exception must not proceed with recovery-only resolved config", readFailed.resolved)

        val genuinelyMissing = loadDraftMeasurementConfig(
            draftId = "d1",
            recoveryDraftId = null,
            videoPathHint = "/v/d1.mp4",
            siteIdHint = null,
            frozenConfigJson = null,
            templates = emptyList(),
            fallbackSite = null,
            readDraft = { null },
            configStore = store,
        )
        assertNull(genuinelyMissing.dbReadError)
        assertTrue(genuinelyMissing.resolved != null)
    }
}
