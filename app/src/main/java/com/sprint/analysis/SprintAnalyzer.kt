package com.sprint.analysis

import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.CandidateFinder
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.PoseSample
import java.io.Closeable

enum class AnalysisStage(val label: String) {
    ReadingVideo("读取视频"),
    TrackingPeople("分离人员轨迹"),
    FilteringCandidates("筛选候选"),
    ExtractingHips("提取髋部轨迹"),
    DetectingCrossings("判断过线"),
    ComputingResult("计算成绩"),
}

data class AnalysisResult(
    val candidates: List<AttemptCandidate>,
    val allTrackCount: Int,
    val discardedReverseTrackIds: List<Long>,
    val actualFrameRate: Double?,
    val warnings: List<String>,
    val trackSamples: List<PoseSample> = emptyList(),
    val frameTimeline: List<FrameTime> = emptyList(),
    val measuredFrameRate: Double? = null,
)

class SprintAnalyzer internal constructor(
    private val sessionFactory: () -> AnalysisSession,
) {
    constructor(
        decoderFactory: () -> VideoFrameDecoder,
        pose: PoseEngine,
    ) : this({ DecoderAnalysisSession(decoderFactory(), pose) })

    fun analyze(
        gates: GatePair,
        distanceM: Double,
        onProgress: (AnalysisStage, Long) -> Unit = { _, _ -> },
    ): AnalysisResult = sessionFactory().use { session ->
        onProgress(AnalysisStage.ReadingVideo, 0L)
        val assembler = TrackAssembler()
        var processedFrames = 0L
        val frameTimeline = ArrayList<FrameTime>()
        val samples = buildList {
            while (true) {
                onProgress(AnalysisStage.ExtractingHips, processedFrames)
                val frame = session.next() ?: break
                processedFrames += 1L
                frameTimeline.add(FrameTime(frame.frameIndex, frame.timestampUs))
                onProgress(AnalysisStage.TrackingPeople, processedFrames)
                addAll(assembler.update(frame.frameIndex, frame.observations, frame.timestampUs))
            }
        }
        onProgress(AnalysisStage.FilteringCandidates, processedFrames)
        val candidates = CandidateFinder(gates, distanceM).find(samples)
        onProgress(AnalysisStage.DetectingCrossings, processedFrames)
        val reverseGates = GatePair(
            start = gates.finish.copy(a = gates.finish.b, b = gates.finish.a),
            finish = gates.start.copy(a = gates.start.b, b = gates.start.a),
        )
        val reverseTrackIds = CandidateFinder(reverseGates, distanceM)
            .find(samples)
            .map { it.trackId }
        onProgress(AnalysisStage.ComputingResult, processedFrames)
        AnalysisResult(
            candidates = candidates,
            allTrackCount = samples.map { it.trackId }.distinct().size,
            discardedReverseTrackIds = reverseTrackIds,
            actualFrameRate = session.actualFrameRate,
            warnings = if (candidates.isEmpty()) listOf("未找到完整候选") else emptyList(),
            trackSamples = samples.toList(),
            frameTimeline = frameTimeline.toList(),
            measuredFrameRate = estimateMeasuredFrameRateFromTimestampsUs(frameTimeline.map { it.timestampUs }),
        )
    }
}

internal data class AnalyzedFrame(
    val frameIndex: Long,
    val timestampUs: Long,
    val observations: List<PoseObservation>,
)

internal interface AnalysisSession : Closeable {
    fun next(): AnalyzedFrame?
    val actualFrameRate: Double?
}

private class DecoderAnalysisSession(
    private val decoder: VideoFrameDecoder,
    private val pose: PoseEngine,
) : AnalysisSession {
    override val actualFrameRate: Double?
        get() = decoder.actualFrameRate

    override fun next(): AnalyzedFrame? {
        val frame = decoder.next() ?: return null
        frame.use {
            return AnalyzedFrame(
                frameIndex = it.index,
                timestampUs = it.timestampUs,
                observations = pose.detect(it),
            )
        }
    }

    override fun close() = decoder.close()
}
