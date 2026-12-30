package com.sprint.analysis

import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.PoseSample
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
        poseInputMaxWidth: Int? = null,
    ) : this({ DecoderAnalysisSession(decoderFactory(), pose, poseInputMaxWidth) })

    fun analyze(
        gates: GatePair,
        distanceM: Double,
        onProgress: (AnalysisStage, Long) -> Unit = { _, _ -> },
    ): AnalysisResult = sessionFactory().use { session ->
        onProgress(AnalysisStage.ReadingVideo, 0L)
        if (session is PipelinedAnalysisSession) {
            analyzePipelined(session, gates, distanceM, onProgress)
        } else {
            analyzeSequential(session, gates, distanceM, onProgress)
        }
    }

    private fun analyzeSequential(
        session: AnalysisSession,
        gates: GatePair,
        distanceM: Double,
        onProgress: (AnalysisStage, Long) -> Unit,
    ): AnalysisResult {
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
        return completeAnalysis(
            samples = samples,
            frameTimeline = frameTimeline,
            actualFrameRate = session.actualFrameRate,
            processedFrames = processedFrames,
            gates = gates,
            distanceM = distanceM,
            onProgress = onProgress,
        )
    }

    private fun analyzePipelined(
        session: PipelinedAnalysisSession,
        gates: GatePair,
        distanceM: Double,
        onProgress: (AnalysisStage, Long) -> Unit,
    ): AnalysisResult {
        val assembler = TrackAssembler()
        val frameTimeline = ArrayList<FrameTime>()
        val samples = ArrayList<PoseSample>()
        val processedFrames = consumePipelinedFrames(
            nextDecoded = session::nextDecoded,
            closeSession = session::close,
            closeFrame = VideoFrame::close,
            analyzeFrame = session::analyzeFrame,
            onProgress = onProgress,
            consume = { frame ->
                frameTimeline.add(FrameTime(frame.frameIndex, frame.timestampUs))
                samples.addAll(assembler.update(frame.frameIndex, frame.observations, frame.timestampUs))
            },
        )
        return completeAnalysis(
            samples = samples,
            frameTimeline = frameTimeline,
            actualFrameRate = session.actualFrameRate,
            processedFrames = processedFrames,
            gates = gates,
            distanceM = distanceM,
            onProgress = onProgress,
        )
    }

    private fun completeAnalysis(
        samples: List<PoseSample>,
        frameTimeline: List<FrameTime>,
        actualFrameRate: Double?,
        processedFrames: Long,
        gates: GatePair,
        distanceM: Double,
        onProgress: (AnalysisStage, Long) -> Unit,
    ): AnalysisResult {
        onProgress(AnalysisStage.FilteringCandidates, processedFrames)
        onProgress(AnalysisStage.DetectingCrossings, processedFrames)
        onProgress(AnalysisStage.ComputingResult, processedFrames)
        return buildAnalysisResultFromSamples(
            samples = samples,
            frameTimeline = frameTimeline.toList(),
            allTrackCount = samples.map { it.trackId }.distinct().size,
            measuredFrameRate = estimateMeasuredFrameRateFromTimestampsUs(frameTimeline.map { it.timestampUs }),
            actualFrameRate = actualFrameRate,
            gates = gates,
            distanceM = distanceM,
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

internal interface PipelinedAnalysisSession : AnalysisSession {
    fun nextDecoded(): VideoFrame?
    fun analyzeFrame(frame: VideoFrame): AnalyzedFrame
}

private class DecoderAnalysisSession(
    private val decoder: VideoFrameDecoder,
    private val pose: PoseEngine,
    private val poseInputMaxWidth: Int?,
) : PipelinedAnalysisSession {
    override val actualFrameRate: Double?
        get() = decoder.actualFrameRate

    override fun next(): AnalyzedFrame? = nextDecoded()?.let(::analyzeFrame)

    override fun nextDecoded(): VideoFrame? = decoder.next()

    override fun analyzeFrame(frame: VideoFrame): AnalyzedFrame = frame.use { original ->
        val scaled = if (poseInputMaxWidth != null && original.bitmap.width > poseInputMaxWidth) {
            copyScaledBitmap(original.bitmap, poseInputMaxWidth)
        } else {
            null
        }
        try {
            val detectionFrame = if (scaled == null) {
                original
            } else {
                VideoFrame(original.index, original.timestampUs, scaled)
            }
            AnalyzedFrame(
                frameIndex = original.index,
                timestampUs = original.timestampUs,
                observations = pose.detect(detectionFrame),
            )
        } finally {
            scaled?.recycle()
        }
    }

    override fun close() = decoder.close()
}

internal fun <T> consumePipelinedFrames(
    nextDecoded: () -> T?,
    closeSession: () -> Unit,
    closeFrame: (T) -> Unit,
    analyzeFrame: (T) -> AnalyzedFrame,
    onProgress: (AnalysisStage, Long) -> Unit,
    consume: (AnalyzedFrame) -> Unit,
): Long {
    val queue = ArrayBlockingQueue<T>(2)
    val cancelled = AtomicBoolean()
    val producerDone = AtomicBoolean()
    val producerFailure = AtomicReference<Throwable?>()
    val closedOnce = AtomicBoolean()
    fun closeSessionOnce() {
        if (closedOnce.compareAndSet(false, true)) runCatching { closeSession() }
    }
    val producer = Thread(
        {
            var unsent: T? = null
            try {
                while (!cancelled.get()) {
                    val decoded = nextDecoded() ?: break
                    unsent = decoded
                    while (!cancelled.get()) {
                        if (queue.offer(decoded, 50, TimeUnit.MILLISECONDS)) {
                            unsent = null
                            break
                        }
                    }
                }
            } catch (failure: Throwable) {
                producerFailure.compareAndSet(null, failure)
                cancelled.set(true)
            } finally {
                runCatching { unsent?.let(closeFrame) }
                producerDone.set(true)
            }
        },
        "sprint-analysis-decoder",
    ).apply { isDaemon = true }

    var processedFrames = 0L
    var completedNormally = false
    producer.start()
    try {
        while (true) {
            if (Thread.currentThread().isInterrupted) {
                throw CancellationException("Analysis interrupted")
            }
            producerFailure.get()?.let { throw it }
            val frame = queue.poll(50, TimeUnit.MILLISECONDS)
            if (frame == null) {
                if (producerDone.get() && queue.isEmpty()) {
                    producerFailure.get()?.let { throw it }
                    break
                }
                continue
            }
            try {
                onProgress(AnalysisStage.ExtractingHips, processedFrames)
            } catch (failure: Throwable) {
                runCatching { closeFrame(frame) }
                throw failure
            }
            val analyzed = analyzeFrame(frame)
            processedFrames += 1L
            consume(analyzed)
            onProgress(AnalysisStage.TrackingPeople, processedFrames)
        }
        completedNormally = true
    } catch (interrupted: InterruptedException) {
        Thread.currentThread().interrupt()
        throw CancellationException("Analysis interrupted").apply { initCause(interrupted) }
    } finally {
        cancelled.set(true)
        if (!completedNormally) closeSessionOnce()
        runCatching { producer.join(2_000L) }
        while (true) {
            val pending = queue.poll() ?: break
            runCatching { closeFrame(pending) }
        }
    }
    return processedFrames
}
