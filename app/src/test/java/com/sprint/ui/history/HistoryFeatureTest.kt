package com.sprint.ui.history

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.FakeRecordDao
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.SprintRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFeatureTest {
    private fun snapshotJson(siteId: String = "site-a", siteName: String = "旧北场"): String =
        DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = siteId,
                prepSeconds = 50,
                windowSeconds = 70,
                fps = 120,
                reason = "ManualStop",
                target = TestTarget.MaxSpeed,
                runUpMeters = 30.0,
                distanceMeters = 10.0,
                gates = com.sprint.data.defaultGatePair(),
                gatesVerified = true,
                siteName = siteName,
                decelMeters = 20.0,
                lensLabel = "主摄",
                cameraId = "0",
                videoWidth = 1920,
                videoHeight = 1080,
                actualFps = 119.4,
                selectedTrackId = 7L,
                qualityWarnings = listOf("末端有短时遮挡"),
            ),
        )

    private suspend fun seedConfirmed(
        repo: SprintRepository,
        id: String,
        protocol: ProtocolKey,
        speed: Double,
        createdAt: Long,
        reviewed: Boolean = false,
        candidateCount: Int = 1,
        snapshot: String = snapshotJson(),
        confidence: Double? = 0.94,
        autoStartUs: Long? = 1_000_000L,
        autoFinishUs: Long? = 2_250_000L,
        startUs: Long = 1_000_000L,
        finishUs: Long = 2_250_000L,
        videoUri: String = "/videos/$id.mp4",
    ): RecordEntity {
        repo.createDraft(protocol, videoUri = videoUri, configSnapshotJson = snapshot, id = id, createdAtEpochMs = createdAt)
        return repo.confirm(
            id = id,
            startUs = startUs,
            finishUs = finishUs,
            speedMps = speed,
            reviewed = reviewed,
            candidateCount = candidateCount,
            confidence = confidence,
            autoStartUs = autoStartUs,
            autoFinishUs = autoFinishUs,
        )
    }

    @Test
    fun `pb and trend isolate target runUp and distance including 20 30 40m`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val base = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val runUp20 = base.copy(runUpCm = 2000)
        val runUp40 = base.copy(runUpCm = 4000)
        val distance20 = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)
        val distance30 = ProtocolKey(TestTarget.MaxSpeed, 3000, 30000)
        val general = base.copy(target = TestTarget.GeneralFlying)

        val p30 = seedConfirmed(repo, "p30", base, 8.0, 100L)
        seedConfirmed(repo, "u20", runUp20, 8.4, 200L)
        seedConfirmed(repo, "u40", runUp40, 8.9, 300L)
        seedConfirmed(repo, "d20", distance20, 7.1, 400L)
        seedConfirmed(repo, "d30", distance30, 7.5, 500L)
        seedConfirmed(repo, "gen", general, 11.0, 600L)
        repo.createDraft(base, id = "draft", createdAtEpochMs = 700L)

        assertEquals("u20", repo.best(runUp20)?.id)
        assertEquals("p30", repo.best(base)?.id)
        assertEquals("u40", repo.best(runUp40)?.id)
        assertEquals("d20", repo.best(distance20)?.id)
        assertEquals("d30", repo.best(distance30)?.id)
        assertEquals("gen", repo.best(general)?.id)
        assertNull(repo.best(base.copy(runUpCm = 3500)))

        val service = HistoryQueryService(repo)
        assertEquals(listOf("p30"), service.loadTrend(base, TrendMetric.SPEED).points.map { it.recordId })
        assertEquals(listOf("u20"), service.loadTrend(runUp20, TrendMetric.SPEED).points.map { it.recordId })
        assertEquals(listOf("u40"), service.loadTrend(runUp40, TrendMetric.SPEED).points.map { it.recordId })
        assertEquals(listOf("d20"), service.loadTrend(distance20, TrendMetric.TIME).points.map { it.recordId })
        assertEquals(listOf("d30"), service.loadTrend(distance30, TrendMetric.TIME).points.map { it.recordId })
        assertEquals(listOf("gen"), service.loadTrend(general, TrendMetric.SPEED).points.map { it.recordId })
        assertEquals(1, service.loadList(HistoryFilter(protocol = base)).records.size)
        assertEquals(p30.id, service.loadList().pbByProtocol.getValue(base).record?.id)
    }

    @Test
    fun `history filter is reverse chronological and trend switches time and speed`() = runBlocking {
        val repo = SprintRepository(FakeRecordDao())
        val protocolA = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val protocolB = ProtocolKey(TestTarget.GeneralFlying, 3000, 10000)
        seedConfirmed(repo, "older", protocolA, 8.0, 100L, startUs = 1_000_000L, finishUs = 2_250_000L)
        seedConfirmed(repo, "newer", protocolA, 10.0, 300L, startUs = 1_000_000L, finishUs = 2_000_000L)
        seedConfirmed(repo, "middleB", protocolB, 9.5, 200L, startUs = 1_000_000L, finishUs = 2_100_000L)
        seedConfirmed(repo, "runUpOther", protocolA.copy(runUpCm = 2000), 9.0, 400L)

        val service = HistoryQueryService(repo)
        val all = service.loadList()
        assertEquals(listOf("runUpOther", "newer", "middleB", "older"), all.records.map { it.id })

        val filtered = service.loadList(
            HistoryFilter(target = TestTarget.MaxSpeed, runUpCm = 3000, distanceMm = 10000),
        )
        assertEquals(listOf("newer", "older"), filtered.records.map { it.id })
        assertEquals(2, filtered.records.size)

        val trendA = service.loadTrend(protocolA, TrendMetric.TIME)
        assertFalse(trendA.failed)
        assertEquals(listOf("older", "newer"), trendA.points.map { it.recordId })
        assertEquals(1.25, trendA.points[0].value, 0.000001)
        assertEquals(1.0, trendA.points[1].value, 0.000001)

        val speedTrend = service.loadTrend(protocolA, TrendMetric.SPEED)
        assertEquals(8.0, speedTrend.points[0].value, 0.000001)
        assertEquals(10.0, speedTrend.points[1].value, 0.000001)
    }

    @Test
    fun `query exceptions surface as incomparable instead of no records or no pb`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        seedConfirmed(repo, "real", protocol, 8.0, 100L)
        val service = HistoryQueryService(repo)

        dao.failBestQuery = true
        val pbFailure = service.loadList(HistoryFilter(protocol = protocol))
        assertFalse(pbFailure.failed)
        assertEquals(1, pbFailure.records.size)
        val pbLookup = pbFailure.pbByProtocol.getValue(protocol)
        assertTrue(pbLookup.failed)
        assertNull(pbLookup.record)

        dao.failBestQuery = false
        dao.failProtocolHistoryQuery = true
        val trendFailure = service.loadTrend(protocol, TrendMetric.SPEED)
        assertTrue(trendFailure.failed)
        assertTrue(trendFailure.points.isEmpty())
        assertEquals(1, service.loadList(HistoryFilter(protocol = protocol)).records.size)

        dao.failProtocolHistoryQuery = false
        dao.failHistoryQuery = true
        val listFailure = service.loadList()
        assertTrue(listFailure.failed)
        assertTrue(listFailure.records.isEmpty())
    }

    @Test
    fun `filter summary uses compact timing numbers`() {
        assertEquals("全部协议", HistoryLogic.activeFilterSummary(HistoryFilter()))
        assertEquals(
            "最高速度分段 · 助跑 30m",
            HistoryLogic.activeFilterSummary(HistoryFilter(target = TestTarget.MaxSpeed, runUpCm = 3000)),
        )
        assertEquals(
            "分段 10m",
            HistoryLogic.activeFilterSummary(HistoryFilter(distanceMm = 10000)),
        )
        assertEquals(
            "最高速度分段 · 助跑 30m · 分段 10m",
            HistoryLogic.activeFilterSummary(HistoryFilter(protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000))),
        )
        assertEquals(
            "助跑 30.5m",
            HistoryLogic.activeFilterSummary(HistoryFilter(runUpCm = 3050)),
        )
    }

    @Test
    fun `row warning text only maps recognition incomplete warnings for reviewed records`() {
        assertNull(HistoryLogic.rowWarningText(reviewed = true, warnings = emptyList()))
        assertEquals(
            "自动识别不完整，结果经人工确认",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("未找到完整候选")),
        )
        assertEquals(
            "自动识别不完整，结果经人工确认",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("低置信度分流警告")),
        )
        assertEquals(
            "自动识别不完整，结果经人工确认",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("识别置信度偏低（72%）")),
        )
        assertEquals(
            "质量提示：光线偏暗",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("光线偏暗")),
        )
        assertEquals(
            "质量提示：末端有短时遮挡",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("末端有短时遮挡")),
        )
        assertEquals(
            "自动识别不完整，结果经人工确认\n质量提示：光线偏暗",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("识别置信度偏低", "光线偏暗")),
        )
        assertEquals(
            "质量提示：原视频已删除，无法复核原始画面",
            HistoryLogic.rowWarningText(reviewed = true, warnings = listOf("原视频已删除，无法复核原始画面")),
        )
        assertEquals(
            "质量警告：光线偏暗",
            HistoryLogic.rowWarningText(reviewed = false, warnings = listOf("光线偏暗")),
        )
        assertEquals(
            "质量警告：低置信度分流警告",
            HistoryLogic.rowWarningText(reviewed = false, warnings = listOf("低置信度分流警告")),
        )
    }

    @Test
    fun `detail uses frozen record evidence and survives site edits and deletion`() = runBlocking {
        val repo = SprintRepository(FakeRecordDao())
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val record = seedConfirmed(
            repo = repo,
            id = "detail-1",
            protocol = protocol,
            speed = 8.0,
            createdAt = 123456L,
            reviewed = true,
            candidateCount = 4,
            confidence = 0.72,
            autoStartUs = 1_000_000L,
            autoFinishUs = 2_200_000L,
            startUs = 1_020_000L,
            finishUs = 2_270_000L,
            videoUri = "content://videos/detail-1",
        )

        val detail = HistoryDetailMapper.from(record, videoAvailable = true)
        assertTrue(detail.videoAvailable)
        assertEquals("旧北场", detail.siteLabel)
        assertEquals(4, detail.record.candidateCount)
        assertEquals(7L, detail.snapshot?.selectedTrackId)
        assertEquals(20.0, detail.snapshot?.decelMeters)
        assertEquals("主摄", detail.snapshot?.lensLabel)
        assertEquals(1920, detail.snapshot?.videoWidth)
        assertEquals(1080, detail.snapshot?.videoHeight)
        assertEquals(120, detail.snapshot?.fps)
        assertEquals(119.4, detail.snapshot?.actualFps)
        assertEquals(20_000L, detail.manualStartDeltaUs)
        assertEquals(70_000L, detail.manualFinishDeltaUs)
        assertTrue(detail.record.reviewed)
        assertTrue(detail.warnings.any { it.contains("末端有短时遮挡") })
        assertTrue(detail.warnings.any { it.contains("置信度") })
        assertNotNull(detail.snapshot?.gates)

        val deletedVideo = record.copy(videoDeleted = true)
        val deletedDetail = HistoryDetailMapper.from(deletedVideo, videoAvailable = true)
        assertFalse(deletedDetail.videoAvailable)
        assertTrue(deletedDetail.warnings.any { it.contains("视频已删除") })
        assertEquals(RecordStatus.CONFIRMED, repo.byId("detail-1")?.status)
    }
}
