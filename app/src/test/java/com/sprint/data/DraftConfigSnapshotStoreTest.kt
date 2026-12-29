package com.sprint.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftConfigSnapshotStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `file config store persists across instances and rejects unsafe ids`() {
        val dir = tempFolder.newFolder("config-store")
        val store1 = FileDraftMeasurementConfigStore(dir)
        assertTrue(store1.write("recovery-abc", "{\"runUpCm\":3000}"))
        assertFalse(store1.write("../escape", "{}"))

        val store2 = FileDraftMeasurementConfigStore(dir)
        assertEquals("{\"runUpCm\":3000}", store2.read("recovery-abc"))
        assertNull(store2.read("../escape"))
    }

    @Test
    fun `capture draft store persists config sidecar even when DB insert fails`() = runBlocking {
        val videoDir = tempFolder.newFolder("videos")
        val store = FileDraftMeasurementConfigStore(tempFolder.newFolder("sidecar-configs"))
        val dao = FakeRecordDao().apply { failInsert = IllegalStateException("db down") }
        val repo = SprintRepository(dao)
        val videoStore = VideoStore(videoDir)
        val captureStore = CaptureDraftStore(
            site = SiteTemplate(id = "site-snap", name = "快照场地", runUpMeters = 40.0, distanceMeters = 15.0),
            timing = com.sprint.core.measurement.TimingConfig(prepSeconds = 5, windowSeconds = 30),
            repository = repo,
            videoStore = videoStore,
            idFactory = { "sidecar-draft-1" },
            configStore = store,
        )
        val temp = tempFolder.newFile("capture-src.mp4").apply { writeText("bytes") }

        val error = runCatching {
            captureStore.save(
                com.sprint.camera.RecordedVideo(temp, 1280, 720, 60),
                com.sprint.ui.capture.CaptureFinishReason.ManualStop,
            )
        }.exceptionOrNull()

        assertTrue(error is com.sprint.ui.capture.CaptureDraftSaveException)
        val json = store.read("sidecar-draft-1")
        assertTrue("sidecar config must be persisted before DB insert", json != null)
        val snapshot = DraftConfigSnapshotCodec.decode(json)
        assertEquals(15.0, snapshot?.distanceMeters ?: 0.0, 0.0)
        assertEquals(40.0, snapshot?.runUpMeters ?: 0.0, 0.0)
        assertEquals(15000, snapshot?.distanceMm)
        assertTrue(snapshot?.gatesVerified == true)
    }
}
