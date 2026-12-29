package com.sprint.data

import com.sprint.core.measurement.TimingConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OrphanCaptureRecoveryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val now = 1_800_000_000_000L
    private val site = SiteTemplate(id = "site-real", name = "真实场地", runUpMeters = 35.0, distanceMeters = 7.5, fps = 60)

    @Test
    fun `pending snapshot freezes capture config but leaves gates unverified`() {
        val json = pendingCaptureSnapshotJson(
            site = site,
            timing = TimingConfig(prepSeconds = 12, windowSeconds = 34),
            fps = 120,
            videoWidth = 1280,
            videoHeight = 720,
            cameraId = "camera-2",
            nowEpochMs = now,
        )

        val snapshot = requireNotNull(DraftConfigSnapshotCodec.decode(json))
        assertEquals("PendingCapture", snapshot.reason)
        assertFalse(snapshot.gatesVerified)
        assertEquals(site.gates, snapshot.gates)
        assertEquals(3500, snapshot.runUpCm)
        assertEquals(7500, snapshot.distanceMm)
        assertEquals(120, snapshot.fps)
        assertEquals(120.0, snapshot.actualFps ?: 0.0, 0.0)
        assertEquals(1280, snapshot.videoWidth)
        assertEquals(720, snapshot.videoHeight)
        assertEquals("camera-2", snapshot.cameraId)
        assertEquals(12, snapshot.prepSeconds)
        assertEquals(34, snapshot.windowSeconds)
    }

    @Test
    fun `pending sidecar writes exact snapshot beside safely named capture before mp4 exists`() {
        val captures = tempFolder.newFolder("captures")
        val output = File(captures, "capture_abc-123.mp4")
        val json = pendingJson()
        val writer = PendingCaptureSidecar(captures)

        assertTrue(writer.write(output, json))
        assertEquals(json, File(captures, "capture_abc-123.json").readText())
        assertFalse(writer.write(File(captures.parentFile, "capture_outside.mp4"), json))
        assertFalse(writer.write(File(captures, "other.mp4"), json))
    }

    @Test
    fun `scan pairs cooled mp4 with valid sidecar and removes only stale unpaired sidecars`() {
        val captures = tempFolder.newFolder("captures")
        val mp4 = capture(captures, "capture_with-sidecar.mp4", ageMs = 20_000L)
        val sidecar = sidecar(captures, "capture_with-sidecar.json", pendingJson(), ageMs = 20_000L)
        val plain = capture(captures, "capture_plain.mp4", ageMs = 20_000L)
        val staleUnpaired = sidecar(captures, "capture_stale.json", pendingJson(), ageMs = 20_000L)
        val recentUnpaired = sidecar(captures, "capture_recent.json", pendingJson(), ageMs = 1_000L)

        val orphans = OrphanCaptureRecovery(captures) { now }.scan()

        assertEquals(listOf("capture_plain.mp4", "capture_with-sidecar.mp4"), orphans.map { it.file.name })
        val paired = orphans.single { it.file == mp4 }
        assertTrue(paired.hasSidecar)
        assertNotNull(paired.sidecarSnapshotJson)
        assertEquals(mp4.length(), paired.sizeBytes)
        assertEquals(mp4.lastModified(), paired.lastModifiedMs)
        assertFalse(orphans.single { it.file == plain }.hasSidecar)
        assertFalse(staleUnpaired.exists())
        assertTrue(recentUnpaired.exists())
        assertTrue(sidecar.exists())
    }

    @Test
    fun `scan excludes recent invalid nested empty and malformed sidecar captures`() {
        val captures = tempFolder.newFolder("captures")
        capture(captures, "capture_recent.mp4", ageMs = 15_000L)
        capture(captures, "capture_empty.mp4", ageMs = 20_000L, contents = "")
        capture(captures, "other.mp4", ageMs = 20_000L)
        val nested = File(captures, "nested").apply { mkdirs() }
        capture(nested, "capture_nested.mp4", ageMs = 20_000L)
        val malformed = capture(captures, "capture_malformed.mp4", ageMs = 20_000L)
        sidecar(captures, "capture_malformed.json", "not-json", ageMs = 20_000L)

        val orphans = OrphanCaptureRecovery(captures) { now }.scan()

        assertEquals(listOf(malformed.name), orphans.map { it.file.name })
        assertFalse(orphans.single().hasSidecar)
        assertNull(orphans.single().sidecarSnapshotJson)
    }

    @Test
    fun `owned capture path rejects traversal non mp4 outside and nested files`() {
        val captures = tempFolder.newFolder("captures")
        val recovery = OrphanCaptureRecovery(captures) { now }

        assertNotNull(recovery.ownedCaptureFile("capture_abc-123.mp4"))
        listOf(
            "../videos/capture_escape.mp4",
            "videos/capture_escape.mp4",
            "nested/capture_nested.mp4",
            "capture_bad.txt",
            "other.mp4",
            "capture_.mp4",
            "",
        ).forEach { name -> assertNull(name, recovery.ownedCaptureFile(name)) }
    }

    @Test
    fun `delete requires safe cooled direct file and removes matching sidecar`() {
        val captures = tempFolder.newFolder("captures")
        val recovery = OrphanCaptureRecovery(captures) { now }
        val mp4 = capture(captures, "capture_delete.mp4", ageMs = 20_000L)
        val json = sidecar(captures, "capture_delete.json", pendingJson(), ageMs = 20_000L)
        val recent = capture(captures, "capture_keep.mp4", ageMs = 10_000L)
        val outside = capture(tempFolder.root, "capture_outside.mp4", ageMs = 20_000L)

        assertFalse(recovery.delete("../capture_outside.mp4"))
        assertFalse(recovery.delete(recent.name))
        assertTrue(outside.exists())
        assertTrue(recent.exists())
        assertTrue(recovery.delete(mp4.name))
        assertFalse(mp4.exists())
        assertFalse(json.exists())
    }

    @Test
    fun `recovered snapshot changes reason timestamp and forces gates unverified`() {
        val pending = requireNotNull(DraftConfigSnapshotCodec.decode(pendingJson()))
        val verified = pending.copy(reason = "ManualStop", gatesVerified = true, updatedAtEpochMs = 1L)
        val json = recoveredOrphanSnapshotJson(DraftConfigSnapshotCodec.encode(verified), now)

        val recovered = requireNotNull(DraftConfigSnapshotCodec.decode(json))
        assertEquals("OrphanRecovered", recovered.reason)
        assertFalse(recovered.gatesVerified)
        assertEquals(now, recovered.updatedAtEpochMs)
        assertEquals(pending.gates, recovered.gates)
        assertEquals(pending.protocolValues(), recovered.protocolValues())
    }

    @Test
    fun `recovered snapshot rejects incomplete config instead of fabricating defaults`() {
        val missingGates = DraftConfigSnapshot(
            siteId = "site-real",
            prepSeconds = 10,
            windowSeconds = 20,
            fps = 60,
            reason = "PendingCapture",
            target = site.target,
            runUpCm = 3000,
            distanceMm = 5000,
            gates = null,
            gatesVerified = false,
        )
        val missingProtocol = requireNotNull(DraftConfigSnapshotCodec.decode(pendingJson())).copy(runUpCm = null, runUpMeters = null)

        assertNull(recoveredOrphanSnapshotJson(DraftConfigSnapshotCodec.encode(missingGates), now))
        assertNull(recoveredOrphanSnapshotJson(DraftConfigSnapshotCodec.encode(missingProtocol), now))
    }

    @Test
    fun `adopt finalizes video creates incomplete draft and deletes sidecar`() = runBlocking {
        val captures = tempFolder.newFolder("captures")
        val videos = tempFolder.newFolder("videos")
        val configs = MapConfigStore()
        val dao = FakeRecordDao()
        val repository = SprintRepository(dao)
        val mp4 = capture(captures, "capture_adopt.mp4", ageMs = 20_000L)
        val json = sidecar(captures, "capture_adopt.json", pendingJson(), ageMs = 20_000L)
        val adopter = adopter(captures, repository, videos, configs)

        val adopted = adopter.adopt(mp4.name, "recovered-1")

        val draft = requireNotNull(repository.byId("recovered-1"))
        assertEquals("recovered-1", adopted.draftId)
        assertEquals(site.id, adopted.siteId)
        assertEquals(RecordStatus.INCOMPLETE, draft.status)
        assertEquals(adopted.videoPath, draft.videoUri)
        assertEquals("video-bytes", File(adopted.videoPath).readText())
        assertEquals("OrphanRecovered", DraftConfigSnapshotCodec.decode(draft.configSnapshotJson)?.reason)
        assertFalse(DraftConfigSnapshotCodec.decode(draft.configSnapshotJson)?.gatesVerified ?: true)
        assertEquals(draft.configSnapshotJson, configs.data["recovered-1"])
        assertFalse(mp4.exists())
        assertFalse(json.exists())
        assertEquals(0, dao.confirmCallCount)
    }

    @Test
    fun `adopt rejects missing usable snapshot without moving video`() = runBlocking {
        val captures = tempFolder.newFolder("captures")
        val videos = tempFolder.newFolder("videos")
        val repository = SprintRepository(FakeRecordDao())
        val mp4 = capture(captures, "capture_plain.mp4", ageMs = 20_000L)
        val adopter = adopter(captures, repository, videos, MapConfigStore())

        val failure = runCatching { adopter.adopt(mp4.name, "recovered-2") }.exceptionOrNull()

        assertNotNull(failure)
        assertTrue(mp4.isFile)
        assertEquals("video-bytes", mp4.readText())
        assertNull(repository.byId("recovered-2"))
    }

    @Test
    fun `adopt config write failure restores original video`() = runBlocking {
        val captures = tempFolder.newFolder("captures")
        val videos = tempFolder.newFolder("videos")
        val configs = MapConfigStore().apply { failWrite = true }
        val repository = SprintRepository(FakeRecordDao())
        val mp4 = capture(captures, "capture_config_failure.mp4", ageMs = 20_000L)
        sidecar(captures, "capture_config_failure.json", pendingJson(), ageMs = 20_000L)
        val adopter = adopter(captures, repository, videos, configs)

        val failure = runCatching { adopter.adopt(mp4.name, "recovered-3") }.exceptionOrNull()

        assertNotNull(failure)
        assertTrue(mp4.isFile)
        assertEquals("video-bytes", mp4.readText())
        assertFalse(File(videos, "recovered-3.mp4").exists())
        assertNull(repository.byId("recovered-3"))
    }

    @Test
    fun `adopt database failure restores original video and never confirms record`() = runBlocking {
        val captures = tempFolder.newFolder("captures")
        val videos = tempFolder.newFolder("videos")
        val dao = FakeRecordDao().apply { failInsert = IllegalStateException("db down") }
        val repository = SprintRepository(dao)
        val mp4 = capture(captures, "capture_db_failure.mp4", ageMs = 20_000L)
        sidecar(captures, "capture_db_failure.json", pendingJson(), ageMs = 20_000L)
        val adopter = adopter(captures, repository, videos, MapConfigStore())

        val failure = runCatching { adopter.adopt(mp4.name, "recovered-4") }.exceptionOrNull()

        assertNotNull(failure)
        assertTrue(mp4.isFile)
        assertEquals("video-bytes", mp4.readText())
        assertFalse(File(videos, "recovered-4.mp4").exists())
        assertEquals(0, dao.confirmCallCount)
    }

    private fun pendingJson(): String = pendingCaptureSnapshotJson(
        site = site,
        timing = TimingConfig(prepSeconds = 10, windowSeconds = 25),
        fps = site.fps,
        videoWidth = site.videoWidth,
        videoHeight = site.videoHeight,
        cameraId = "camera-1",
        nowEpochMs = now - 30_000L,
    )

    private fun adopter(
        captures: File,
        repository: SprintRepository,
        videos: File,
        configs: MapConfigStore,
    ): OrphanCaptureAdopter = OrphanCaptureAdopter(
        recovery = OrphanCaptureRecovery(captures) { now },
        repository = repository,
        videoStore = VideoStore(videos),
        configStore = configs,
    )

    private fun capture(dir: File, name: String, ageMs: Long, contents: String = "video-bytes"): File =
        File(dir, name).apply {
            writeText(contents)
            setLastModified(now - ageMs)
        }

    private fun sidecar(dir: File, name: String, json: String, ageMs: Long): File =
        File(dir, name).apply {
            writeText(json)
            setLastModified(now - ageMs)
        }

    private fun DraftConfigSnapshot.protocolValues(): Triple<Any?, Int?, Int?> = Triple(target, runUpCm, distanceMm)

    private class MapConfigStore : DraftMeasurementConfigStore {
        val data = mutableMapOf<String, String>()
        var failWrite = false

        override fun read(id: String): String? = data[id]

        override fun write(id: String, json: String): Boolean {
            if (failWrite) return false
            data[id] = json
            return true
        }
    }
}
