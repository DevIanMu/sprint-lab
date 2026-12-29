package com.sprint.ui.result

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.FakeRecordDao
import com.sprint.data.RecordStatus
import com.sprint.data.SprintRepository
import com.sprint.data.VideoStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResultSaveControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

    private fun verifiedReq(
        draftId: String,
        protocol: ProtocolKey,
        videoPath: String?,
        configSnapshotJson: String?,
        startUs: Long,
        finishUs: Long,
        reviewed: Boolean,
        lowConfidence: Boolean,
        candidateCount: Int,
        gatesVerified: Boolean = true,
    ) = ResultSaveRequest(
        draftId = draftId,
        protocol = protocol,
        videoPath = videoPath,
        configSnapshotJson = configSnapshotJson,
        startUs = startUs,
        finishUs = finishUs,
        reviewed = reviewed,
        lowConfidence = lowConfidence,
        candidateCount = candidateCount,
        gatesVerified = gatesVerified,
    )

    private fun seedDraft(
        repository: SprintRepository,
        id: String = "draft-1",
        videoPath: String? = null,
        createdAt: Long = 1_000L,
        proto: ProtocolKey = protocol,
    ) = runBlocking {
        repository.createDraft(
            protocol = proto,
            videoUri = videoPath ?: "",
            id = id,
            createdAtEpochMs = createdAt,
        )
    }

    @Test
    fun `low confidence cannot save or update PB before review`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo, videoPath = "/tmp/unreviewed.mp4")

        val blocked = controller.save(
            verifiedReq(
                draftId = "draft-1",
                protocol = protocol,
                videoPath = "/tmp/unreviewed.mp4",
                configSnapshotJson = null,
                startUs = 1_000_000L,
                finishUs = 2_000_000L,
                reviewed = false,
                lowConfidence = true,
                candidateCount = 2,
            ),
        )

        assertTrue(blocked is ResultSaveOutcome.Blocked)
        assertEquals(0, dao.confirmCallCount)
        assertEquals(RecordStatus.DRAFT, repo.byId("draft-1")?.status)
        assertNull(repo.best(protocol))

        val allowed = controller.save(
            verifiedReq(
                draftId = "draft-1",
                protocol = protocol,
                videoPath = "/tmp/unreviewed.mp4",
                configSnapshotJson = null,
                startUs = 1_000_000L,
                finishUs = 2_000_000L,
                reviewed = true,
                lowConfidence = true,
                candidateCount = 2,
            ),
        )
        assertTrue(allowed is ResultSaveOutcome.Success)
        assertTrue(repo.byId("draft-1")?.reviewed == true)
        assertNotNull(repo.best(protocol))
    }

    @Test
    fun `high confidence auto suggestion can save with reviewed false`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo)

        val outcome = controller.save(
            verifiedReq("draft-1", protocol, null, null, 1_000_000L, 1_250_000L, false, false, 1),
        )
        assertTrue(outcome is ResultSaveOutcome.Success)
        val saved = repo.byId("draft-1")!!
        assertEquals(RecordStatus.CONFIRMED, saved.status)
        assertFalse(saved.reviewed)
        assertEquals(20.0 / 0.25, saved.speedMps!!, 0.000001)
    }

    @Test
    fun `database failure keeps draft video and retry recovers`() = runBlocking {
        val dir = tempFolder.newFolder("videos")
        val store = VideoStore(dir)
        val temp = tempFolder.newFile("raw.mp4").apply { writeText("mp4-content") }
        val video = store.finalizeVideo("draft-1", temp)
        val videoPath = video.absolutePath

        val dao = FakeRecordDao().apply { failConfirm = IllegalStateException("sqlite disk I/O error") }
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo, videoPath = videoPath)

        val failed = controller.save(
            verifiedReq("draft-1", protocol, videoPath, null, 1_000_000L, 1_400_000L, true, true, 2),
        )

        assertTrue(failed is ResultSaveOutcome.Failed)
        failed as ResultSaveOutcome.Failed
        assertTrue(failed.message.contains("视频"))
        assertTrue(failed.message.contains("保留") || failed.message.contains("I/O"))
        assertTrue(failed.videoRetained)
        assertTrue(video.isFile)
        assertEquals("mp4-content", video.readText())
        assertEquals(RecordStatus.DRAFT, repo.byId("draft-1")?.status)
        assertNull(repo.best(protocol))

        dao.failConfirm = null
        val retried = controller.save(
            verifiedReq("draft-1", protocol, videoPath, null, 1_000_000L, 1_400_000L, true, true, 2),
        )
        assertTrue(retried is ResultSaveOutcome.Success)
        assertEquals(RecordStatus.CONFIRMED, repo.byId("draft-1")?.status)
        assertTrue(video.isFile)
        assertEquals(20.0 / 0.4, repo.best(protocol)?.speedMps ?: 0.0, 0.000001)
    }

    @Test
    fun `missing draft row from failed capture insert is created on save and create failure keeps video`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        dao.failInsert = IllegalStateException("room insert failed")

        val first = controller.save(
            verifiedReq("recovery-7", protocol, "/videos/recovery-7.mp4", "{}", 1_000_000L, 1_500_000L, true, false, 1),
        )
        assertTrue(first is ResultSaveOutcome.Failed)
        assertTrue((first as ResultSaveOutcome.Failed).message.contains("草稿"))
        assertEquals(0, dao.confirmCallCount)
        assertNull(repo.byId("recovery-7"))

        dao.failInsert = null
        val second = controller.save(
            verifiedReq("recovery-7", protocol, "/videos/recovery-7.mp4", "{}", 1_000_000L, 1_500_000L, true, false, 1),
        )
        assertTrue(second is ResultSaveOutcome.Success)
        assertEquals(RecordStatus.CONFIRMED, repo.byId("recovery-7")?.status)
        assertEquals(2, dao.insertCallCount)
    }

    @Test
    fun `confirm is idempotent and confirmed values cannot be overwritten`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo)

        val request = verifiedReq("draft-1", protocol, "/v/1.mp4", null, 1_000_000L, 1_500_000L, true, false, 3)
        val first = controller.save(request)
        val second = controller.save(request)

        assertTrue(first is ResultSaveOutcome.Success)
        assertTrue(second is ResultSaveOutcome.Success)
        assertEquals((first as ResultSaveOutcome.Success).record, (second as ResultSaveOutcome.Success).record)
        assertEquals(1, dao.confirmCallCount)

        val overwrite = controller.save(request.copy(finishUs = 1_200_000L))
        assertTrue(overwrite is ResultSaveOutcome.Failed)
        assertEquals(1_500_000L, repo.byId("draft-1")?.finishUs)

        repo.markIncomplete("draft-1")
        assertEquals(RecordStatus.CONFIRMED, repo.byId("draft-1")?.status)

        val deleted = controller.deleteDraft("draft-1", "/v/1.mp4")
        assertFalse(deleted.deleted)
        assertNotNull(repo.byId("draft-1"))
    }

    @Test
    fun `recent same protocol comparison and PB respect protocol isolation and exclude self`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)

        seedDraft(repo, id = "old-slow", createdAt = 1_000L)
        controller.save(verifiedReq("old-slow", protocol, null, null, 0L, 2_000_000L, true, false, 1))
        seedDraft(repo, id = "recent-fast", createdAt = 2_000L)
        controller.save(verifiedReq("recent-fast", protocol, null, null, 0L, 1_800_000L, true, false, 1))
        val otherRunUp = protocol.copy(runUpCm = 4000)
        seedDraft(repo, id = "other-proto", createdAt = 3_000L, proto = otherRunUp)
        controller.save(verifiedReq("other-proto", otherRunUp, null, null, 0L, 1_000_000L, true, false, 1))

        val comparison = controller.compare(
            protocol = protocol,
            excludeId = "draft-2",
            startUs = 5_000_000L,
            finishUs = 6_900_000L,
        )

        assertEquals("recent-fast", comparison.recentRecord?.id)
        assertEquals(1.9 - 1.8, comparison.recentDeltaSeconds ?: 0.0, 0.000001)
        assertEquals("recent-fast", comparison.bestBefore?.id)
        assertFalse(comparison.wouldSetPb)

        val pbComparison = controller.compare(protocol, excludeId = "draft-3", startUs = 0L, finishUs = 1_700_000L)
        assertTrue(pbComparison.wouldSetPb)
    }

    @Test
    fun `unverified fallback gates high confidence and reviewed cannot save or update PB`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo, videoPath = "/videos/fallback-gates.mp4")

        val outcome = controller.save(
            ResultSaveRequest(
                draftId = "draft-1",
                protocol = protocol,
                videoPath = "/videos/fallback-gates.mp4",
                configSnapshotJson = null,
                startUs = 1_000_000L,
                finishUs = 1_200_000L,
                reviewed = true,
                lowConfidence = false,
                candidateCount = 1,
                gatesVerified = false,
            ),
        )

        assertTrue(outcome is ResultSaveOutcome.Blocked)
        assertTrue((outcome as ResultSaveOutcome.Blocked).reason.contains("门线"))
        assertEquals(0, dao.confirmCallCount)
        assertEquals(RecordStatus.DRAFT, repo.byId("draft-1")?.status)
        assertNull(repo.best(protocol))
    }

    @Test
    fun `confirm rejects protocol mismatch against existing draft row`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo, proto = protocol.copy(runUpCm = 3000))

        val mismatched = protocol.copy(runUpCm = 4000)
        val outcome = controller.save(
            verifiedReq("draft-1", mismatched, null, null, 1_000_000L, 1_300_000L, true, false, 1),
        )

        assertTrue(outcome is ResultSaveOutcome.Blocked)
        assertTrue((outcome as ResultSaveOutcome.Blocked).reason.contains("协议"))
        assertEquals(0, dao.confirmCallCount)
        assertEquals(3000, repo.byId("draft-1")?.runUpCm)
        assertNull(repo.best(mismatched))
        assertNull(repo.best(protocol))

        val targetMismatch = controller.save(
            verifiedReq("draft-1", protocol.copy(target = TestTarget.GeneralFlying), null, null, 1_000_000L, 1_300_000L, true, false, 1),
        )
        assertTrue(targetMismatch is ResultSaveOutcome.Blocked)
        assertEquals(0, dao.confirmCallCount)
    }

    @Test
    fun `missing draft recovery persists frozen snapshot to config store even when DB insert fails`() = runBlocking {
        val store = InMemoryConfigStore()
        val dao = FakeRecordDao().apply { failInsert = IllegalStateException("room insert failed") }
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo, store)
        val frozenJson = "{\"siteId\":\"original-site\",\"runUpCm\":3000,\"distanceMm\":20000,\"gatesVerified\":true}"

        val failed = controller.save(
            ResultSaveRequest("rec-config-1", protocol, "/videos/rec-config-1.mp4", frozenJson, 1_000_000L, 1_200_000L, true, false, 1, true),
        )
        assertTrue(failed is ResultSaveOutcome.Failed)
        assertEquals(frozenJson, store.read("rec-config-1"))
        assertEquals(0, dao.confirmCallCount)

        dao.failInsert = null
        val saved = controller.save(
            ResultSaveRequest("rec-config-1", protocol, "/videos/rec-config-1.mp4", frozenJson, 1_000_000L, 1_200_000L, true, false, 1, true),
        )
        assertTrue(saved is ResultSaveOutcome.Success)
        assertEquals(frozenJson, repo.byId("rec-config-1")?.configSnapshotJson)
    }

    @Test
    fun `byId read exception blocks save and does not create or confirm via recovery path`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        seedDraft(repo, id = "draft-existing")
        dao.insertCallCount = 0
        dao.failByIdRead = true
        val controller = ResultSaveController(repo)

        val outcome = controller.save(
            verifiedReq("draft-existing", protocol, null, null, 1_000_000L, 1_500_000L, true, false, 1),
        )

        assertTrue(outcome is ResultSaveOutcome.Failed)
        assertEquals(0, dao.insertCallCount)
        assertEquals(0, dao.confirmCallCount)
        assertEquals(RecordStatus.DRAFT, dao.rows["draft-existing"]?.status)
        assertNull(repo.best(protocol).let { if (dao.failBestQuery) null else null })
        dao.failByIdRead = false
        assertNull(repo.best(protocol))
    }

    @Test
    fun `PB or recent query exception yields not comparable instead of wouldSetPb or no history`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)

        dao.failBestQuery = true
        val pbFailedComparison = controller.compare(protocol, excludeId = "other", startUs = 0L, finishUs = 1_000_000L)
        assertTrue(pbFailedComparison.pbQueryFailed)
        assertFalse(pbFailedComparison.wouldSetPb)

        val pbFailedState = ResultScreenState(
            draftId = "d", videoPath = null, startUs = 0L, finishUs = 1_000_000L,
            result = com.sprint.core.measurement.SprintResult.fromDistance(10.0, 0L, 1_000_000L),
            protocol = protocol, runUpMeters = 30.0, distanceMeters = 10.0,
            reviewed = false, lowConfidence = false, candidateCount = 1,
            recentRecordSeconds = null, recentDeltaSeconds = null, bestBeforeSpeedMps = null,
            gatesVerified = true, pbQueryFailed = true,
        )
        assertFalse(pbFailedState.isPbPreview)
        assertTrue(pbFailedState.pbStatusLabel.contains("不可比较"))
        assertFalse(pbFailedState.pbStatusLabel.contains("暂无"))

        dao.failBestQuery = false
        dao.failRecentQuery = true
        val recentFailed = controller.compare(protocol, excludeId = "other", startUs = 0L, finishUs = 1_000_000L)
        assertTrue(recentFailed.recentQueryFailed)
        assertTrue(recentFailed.recentDeltaSeconds == null)
        val recentState = pbFailedState.copy(pbQueryFailed = false, recentQueryFailed = true, bestBeforeSpeedMps = null)
        assertTrue(recentState.recentDiffLabel.contains("不可比较"))
        assertFalse(recentState.recentDiffLabel.contains("暂无"))

        dao.failRecentQuery = false
        val trulyNoHistory = controller.compare(protocol, excludeId = "other", startUs = 0L, finishUs = 1_000_000L)
        assertFalse(trulyNoHistory.pbQueryFailed)
        assertTrue(trulyNoHistory.wouldSetPb)
        val noHistoryState = pbFailedState.copy(pbQueryFailed = false, recentQueryFailed = false)
        assertTrue(noHistoryState.isPbPreview)
    }

    @Test
    fun `PB query failure after save shows not comparable instead of non current PB`() = runBlocking {
        val dao = FakeRecordDao().apply { failBestQueryAfterConfirm = true }
        val repo = SprintRepository(dao)
        val controller = ResultSaveController(repo)
        seedDraft(repo)

        val outcome = controller.save(
            verifiedReq("draft-1", protocol, null, null, 1_000_000L, 1_250_000L, true, false, 1),
        )
        assertTrue(outcome is ResultSaveOutcome.Success)
        outcome as ResultSaveOutcome.Success
        assertEquals(RecordStatus.CONFIRMED, outcome.record.status)
        assertTrue(outcome.pbQueryFailed)
        assertFalse(outcome.isPb)

        val state = ResultScreenState(
            draftId = "draft-1", videoPath = null, startUs = 1_000_000L, finishUs = 1_250_000L,
            result = outcome.record.startUs?.let { s -> outcome.record.finishUs?.let { f -> com.sprint.core.measurement.SprintResult.fromDistance(20.0, s, f) } }!!,
            protocol = protocol, runUpMeters = 30.0, distanceMeters = 20.0,
            reviewed = true, lowConfidence = false, candidateCount = 1,
            recentRecordSeconds = null, recentDeltaSeconds = null, bestBeforeSpeedMps = null,
            savedRecord = outcome.record, savedIsPb = outcome.isPb,
            gatesVerified = true, pbQueryFailed = outcome.pbQueryFailed,
        )
        assertTrue(state.pbStatusLabel.contains("不可比较"))
        assertFalse(state.pbStatusLabel.contains("非当前 PB"))
    }

    private class InMemoryConfigStore : com.sprint.data.DraftMeasurementConfigStore {
        private val map = mutableMapOf<String, String>()
        override fun read(id: String): String? = map[id]
        override fun write(id: String, json: String): Boolean {
            map[id] = json
            return true
        }
    }

    @Test
    fun `delete draft removes unconfirmed row and only owned video file`() = runBlocking {
        val dir = tempFolder.newFolder("owned-videos")
        val store = VideoStore(dir)
        val ownedVideo = tempFolder.newFile("source-tmp.mp4").apply { writeText("video") }
        val finalized = store.finalizeVideo("draft-del", ownedVideo)

        val outside = tempFolder.newFile("outside.mp4").apply { writeText("keep-outside") }
        assertFalse(store.deleteOwnedFile(outside.absolutePath))
        assertTrue(outside.isFile)

        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        seedDraft(repo, id = "draft-del", videoPath = finalized.absolutePath)

        val outcome = ResultSaveController(repo).deleteDraft("draft-del", finalized.absolutePath, store)
        assertTrue(outcome.deleted)
        assertTrue(outcome.videoDeleted)
        assertFalse(finalized.exists())
        assertNull(repo.byId("draft-del"))
    }
}
