package com.sprint.ui.history

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class HistoryInsightsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_800_000_000_000L

    private fun point(id: String, ageMs: Long, value: Double) = TrendPoint(id, now - ageMs, value)

    private fun record(
        id: String,
        speed: Double?,
        atMs: Long = now - 3_600_000L,
        runUpCm: Int = 3000,
        status: String = RecordStatus.CONFIRMED,
        seconds: Double? = 1.12,
    ) = RecordEntity(
        id = id,
        status = status,
        createdAtEpochMs = atMs,
        target = TestTarget.MaxSpeed.name,
        runUpCm = runUpCm,
        distanceMm = 10000,
        videoUri = "/videos/$id.mp4",
        startUs = 1_000_000L,
        finishUs = seconds?.let { 1_000_000L + (it * 1_000_000L).toLong() },
        speedMps = speed,
        reviewed = false,
        candidateCount = 1,
        configSnapshotJson = "{}",
        confidence = 0.5,
    )

    @Test
    fun periodWindowsSplitBoundaryWithoutOverlap() {
        val periodMs = 30 * PERIOD_DAY_MS
        val points = listOf(
            point("cur-in", 0L, 9.0),
            point("cur-start-boundary", periodMs, 9.0),
            point("prev-near", periodMs + 1L, 9.0),
            point("prev-start", 2 * periodMs - 1, 9.0),
            point("too-old", 2 * periodMs + 1L, 1.0),
        )
        val insight = evaluatePeriodInsight(points, 30, now)
        assertEquals(PeriodInsightDirection.FLAT, insight.direction)
        assertEquals(2, insight.currentCount)
        assertEquals(2, insight.previousCount)
        assertEquals(9.0, insight.currentAvgMps!!, 0.0001)
        assertEquals(9.0, insight.previousAvgMps!!, 0.0001)
    }

    @Test
    fun classifiesUpFlatAndDownAroundThreshold() {
        val periodMs = 7 * PERIOD_DAY_MS
        val prev = listOf(point("p1", periodMs + 1_000L, 10.0), point("p2", 2 * periodMs - 10L, 10.0))

        val up = evaluatePeriodInsight(prev + listOf(point("c1", 1L, 10.2), point("c2", 2L, 10.2)), 7, now)
        assertEquals(PeriodInsightDirection.UP, up.direction)
        assertTrue(up.headline.contains("表现上升"))
        assertTrue(up.headline.contains("+2.0%"))
        assertTrue(up.detail.contains("近7天"))

        val flat = evaluatePeriodInsight(prev + listOf(point("c1", 1L, 10.03), point("c2", 2L, 10.03)), 7, now)
        assertEquals(PeriodInsightDirection.FLAT, flat.direction)
        assertTrue(flat.headline.contains("基本持平"))

        val down = evaluatePeriodInsight(prev + listOf(point("c1", 1L, 9.7), point("c2", 2L, 9.7)), 7, now)
        assertEquals(PeriodInsightDirection.DOWN, down.direction)
        assertTrue(down.headline.contains("有所回落"))
        assertTrue(down.headline.contains("-3.0%"))
    }

    @Test
    fun insufficientSamplesNeverGuessDirection() {
        val periodMs = 7 * PERIOD_DAY_MS
        val onlyPrev = listOf(
            point("p1", periodMs + 1000L, 8.0),
            point("p2", periodMs + 2000L, 8.1),
        )
        val oneCur = onlyPrev + point("c1", 10L, 9.5)
        val r1 = evaluatePeriodInsight(oneCur, 7, now)
        assertEquals(PeriodInsightDirection.INSUFFICIENT, r1.direction)
        assertEquals("样本不足", r1.headline)
        assertTrue(r1.detail.contains("本期 1 次"))
        assertTrue(r1.detail.contains("上期 2 次"))

        val r2 = evaluatePeriodInsight(emptyList(), 30, now)
        assertEquals(PeriodInsightDirection.INSUFFICIENT, r2.direction)
        assertEquals("样本不足", r2.headline)
    }

    @Test
    fun allPeriodGivesOverviewWithoutDelta() {
        val overview = evaluatePeriodInsight(
            listOf(point("a", 100L, 8.0), point("b", 200L, 10.0), point("c", 300L, Double.NaN)),
            null,
            now,
        )
        assertEquals(PeriodInsightDirection.OVERVIEW_ONLY, overview.direction)
        assertEquals("全部记录概览", overview.headline)
        assertTrue(overview.detail.contains("共 2 次"))
        assertTrue(overview.detail.contains("最佳 10.00"))
        assertNull(overview.deltaPct)

        val empty = evaluatePeriodInsight(emptyList(), null, now)
        assertEquals("暂无同协议记录", empty.headline)
    }

    @Test
    fun filterByPeriodAndAutoFallbackBehaveAsExpected() {
        val oldRec = record("old", 8.0, atMs = now - 40 * PERIOD_DAY_MS)
        val newRec = record("new", 9.0, atMs = now - 2 * PERIOD_DAY_MS)
        val futureRec = record("future", 9.5, atMs = now + PERIOD_DAY_MS)

        assertEquals(listOf("new"), filterByPeriod(listOf(oldRec, newRec, futureRec), 30, now).map { it.id })
        assertEquals(3, filterByPeriod(listOf(oldRec, newRec, futureRec), null, now).size)

        assertNull(resolveEffectivePeriodDays(30, false, listOf(oldRec), now))
        assertEquals(30, resolveEffectivePeriodDays(30, true, listOf(oldRec), now))
        assertEquals(30, resolveEffectivePeriodDays(30, false, listOf(oldRec, newRec), now))
        assertNull(resolveEffectivePeriodDays(null, false, listOf(oldRec), now))
    }

    @Test
    fun dailyAveragesAggregateWithinSingleProtocolAndIgnoreDrafts() {
        val p1 = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val baseMs = now - 6 * 3_600_000L
        val records = listOf(
            record("a1", 8.0, atMs = baseMs),
            record("a2", 10.0, atMs = baseMs - 1_800_000L),
            record("b1-otherRunUp", 50.0, atMs = baseMs, runUpCm = 2000),
            record("draft", 99.0, atMs = baseMs, status = RecordStatus.DRAFT),
            record("prevDay", 6.0, atMs = baseMs - 24 * 3_600_000L),
        )
        val avgs = dailyAverages(records, protocol = p1, zoneId = zone)
        assertEquals(2, avgs.size)
        assertEquals(2, avgs[0].count)
        assertEquals(9.0, avgs[0].avgSpeedMps, 0.0001)
        assertEquals(10.0, avgs[0].bestSpeedMps, 0.0001)
        assertEquals(listOf("a1", "a2"), avgs[0].recordIds)
        assertEquals(6.0, avgs[1].avgSpeedMps, 0.0001)
        assertTrue(avgs[0].dayKey.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))

        val inferred = dailyAverages(records, protocol = null, zoneId = zone)
        assertEquals(avgs.map { it.dayKey }, inferred.map { it.dayKey })
    }

    @Test
    fun historyRowDisplayContainsOnlyMinimalFieldsAndFormatsValues() {
        val r = record("r1", 8.928, seconds = 1.119)
        val d = toHistoryRowDisplay(r, nowMs = now, zoneId = zone)
        assertEquals("m/s", d.speedUnit)
        assertEquals("8.93", d.speedValue)
        assertEquals("分段 1.12 s", d.secondsText)
        assertTrue(d.timeText.isNotBlank())
        assertFalse(d.toString().contains("人工已确认"))
        assertFalse(d.toString().contains("0.5"))

        val missing = record("r2", null, seconds = null).copy(startUs = null, finishUs = null)
        val md = toHistoryRowDisplay(missing, nowMs = now, zoneId = zone)
        assertEquals("—", md.speedValue)
        assertEquals("耗时不可用", md.secondsText)
    }

    @Test
    fun deltaVsPbUsesHonestChineseDirection() {
        val pb = record("pb", 9.0)
        val slower = record("slower", 8.87)
        assertEquals("当前即同条件最佳", formatSpeedDeltaVsPb(pb, pb))
        assertEquals("比同条件最佳慢 0.13 m/s", formatSpeedDeltaVsPb(slower, pb))
        assertEquals("比同条件最佳快 0.20 m/s", formatSpeedDeltaVsPb(record("faster", 9.2), pb))
        assertEquals("成绩差值暂不可用", formatSpeedDeltaVsPb(record("nan", Double.NaN), pb))
    }

    @Test
    fun trendInsufficientNoticeDistinguishesPeriodShortageFromTotalShortage() {
        assertEquals("再完成 1 条同条件有效记录后显示趋势", trendInsufficientNotice(2, 2, 30))
        assertEquals("再完成 1 条同条件有效记录后显示趋势", trendInsufficientNotice(2, 2, null))
        val msg = trendInsufficientNotice(2, 5, 30)
        assertTrue(msg.contains("本协议共 5 条"))
        assertTrue(msg.contains("全部"))
    }
}
