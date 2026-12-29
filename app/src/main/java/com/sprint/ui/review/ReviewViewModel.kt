package com.sprint.ui.review

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.SprintResult
import kotlin.math.abs

object ReviewPolicy {
    const val LOW_CONFIDENCE_THRESHOLD = 0.8f

    fun requiresReview(candidate: AttemptCandidate?): Boolean =
        candidate == null || !candidate.confidence.isFinite() || candidate.confidence < LOW_CONFIDENCE_THRESHOLD

    fun canSave(lowConfidence: Boolean, reviewed: Boolean): Boolean = !lowConfidence || reviewed
}

class ReviewViewModel(
    distanceM: Double,
    initialStartUs: Long? = null,
    initialFinishUs: Long? = null,
    initialCurrentFrameIndex: Long = 0L,
    initialCurrentFrameTimestampUs: Long = 0L,
    suggestedStartUs: Long? = initialStartUs,
    suggestedFinishUs: Long? = initialFinishUs,
    timeline: List<FrameTime> = emptyList(),
    initiallyReviewed: Boolean = false,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    val suggestedStartUs: Long? = savedStateHandle.get<Long>(KEY_SUGGESTED_START) ?: suggestedStartUs
    val suggestedFinishUs: Long? = savedStateHandle.get<Long>(KEY_SUGGESTED_FINISH) ?: suggestedFinishUs

    var startUs: Long? by mutableStateOf(savedStateHandle.get<Long>(KEY_START) ?: initialStartUs)
        private set
    var finishUs: Long? by mutableStateOf(savedStateHandle.get<Long>(KEY_FINISH) ?: initialFinishUs)
        private set
    var currentFrame: Long by mutableStateOf(
        if (savedStateHandle.contains(KEY_CURRENT_FRAME)) {
            savedStateHandle.get<Long>(KEY_CURRENT_FRAME) ?: 0L
        } else {
            initialCurrentFrameIndex
        },
    )
        private set
    var currentFrameTimestampUs: Long by mutableStateOf(
        if (savedStateHandle.contains(KEY_CURRENT_FRAME_US)) {
            savedStateHandle.get<Long>(KEY_CURRENT_FRAME_US) ?: 0L
        } else {
            initialCurrentFrameTimestampUs
        },
    )
        private set
    var reviewed: Boolean by mutableStateOf(
        if (savedStateHandle.contains(KEY_REVIEWED)) {
            savedStateHandle.get<Boolean>(KEY_REVIEWED) ?: initiallyReviewed
        } else {
            initiallyReviewed
        },
    )
        private set
    var slowMotion: Boolean by mutableStateOf(savedStateHandle.get<Boolean>(KEY_SLOW_MOTION) ?: false)
        private set
    var timeline: List<FrameTime> by mutableStateOf(timeline.sortedBy { it.frameIndex })
        private set

    private var activeDistanceM: Double by mutableStateOf(
        savedStateHandle.get<Double>(KEY_DISTANCE_M) ?: distanceM,
    )
    val distanceM: Double get() = activeDistanceM

    val playbackSpeed: Float get() = if (slowMotion) 0.25f else 1.0f

    fun updateDistanceMeters(value: Double) {
        if (!value.isFinite() || value <= 0.0 || activeDistanceM == value) return
        activeDistanceM = value
        savedStateHandle[KEY_DISTANCE_M] = value
    }

    val result: SprintResult?
        get() {
            val s = startUs
            val f = finishUs
            return if (s != null && f != null && f > s) {
                runCatching { SprintResult.fromDistance(distanceM, s, f) }.getOrNull()
            } else {
                null
            }
        }

    val canConfirm: Boolean get() = result != null

    val startDeltaUs: Long?
        get() = startUs?.let { s -> suggestedStartUs?.let { sug -> if (s != sug) s - sug else null } }

    val finishDeltaUs: Long?
        get() = finishUs?.let { f -> suggestedFinishUs?.let { sug -> if (f != sug) f - sug else null } }

    val hasManualEdits: Boolean
        get() = startUs != suggestedStartUs || finishUs != suggestedFinishUs

    val currentFramePosition: Int
        get() = timeline.indexOfFirst { it.frameIndex == currentFrame }

    init {
        savedStateHandle[KEY_DISTANCE_M] = activeDistanceM
        persist()
        savedStateHandle[KEY_SUGGESTED_START] = this.suggestedStartUs
        savedStateHandle[KEY_SUGGESTED_FINISH] = this.suggestedFinishUs
    }

    fun setStart(value: Long) {
        if (value < 0L) return
        val f = finishUs
        if (f != null && value >= f) return
        if (startUs != value) {
            startUs = value
            reviewed = false
            persist()
        }
    }

    fun setFinish(value: Long) {
        if (value < 0L) return
        val s = startUs
        if (s != null && value <= s) return
        if (finishUs != value) {
            finishUs = value
            reviewed = false
            persist()
        }
    }

    fun setCurrentFrame(frameIndex: Long, timestampUs: Long) {
        if (frameIndex < 0L) return
        currentFrame = frameIndex
        currentFrameTimestampUs = timestampUs
        persist()
    }

    fun updateTimeline(frames: List<FrameTime>) {
        val sorted = frames.sortedBy { it.frameIndex }
        timeline = sorted
        val match = sorted.firstOrNull { it.frameIndex == currentFrame }
        if (match != null) {
            currentFrameTimestampUs = match.timestampUs
            persist()
        } else if (sorted.isNotEmpty()) {
            val nearest = sorted.minByOrNull { abs(it.timestampUs - currentFrameTimestampUs) } ?: sorted.first()
            setCurrentFrame(nearest.frameIndex, nearest.timestampUs)
        }
    }

    fun seekToFrame(frameIndex: Long) {
        val frames = timeline
        if (frames.isEmpty()) return
        val target = frames.firstOrNull { it.frameIndex == frameIndex }
            ?: frames.minByOrNull { abs(it.frameIndex - frameIndex) }
            ?: return
        setCurrentFrame(target.frameIndex, target.timestampUs)
    }

    fun seekToPosition(position: Int) {
        val frames = timeline
        if (frames.isEmpty()) return
        val target = frames[position.coerceIn(0, frames.lastIndex)]
        setCurrentFrame(target.frameIndex, target.timestampUs)
    }

    fun previousFrame() = stepFrame(-1)

    fun nextFrame() = stepFrame(1)

    fun setStartToCurrentFrame() = setStart(currentFrameTimestampUs)

    fun setFinishToCurrentFrame() = setFinish(currentFrameTimestampUs)

    fun toggleSlowMotion() {
        writeSlowMotion(!slowMotion)
    }

    fun stopSlowMotion() = writeSlowMotion(false)

    private fun writeSlowMotion(enabled: Boolean) {
        slowMotion = enabled
        savedStateHandle[KEY_SLOW_MOTION] = slowMotion
    }

    fun confirmReview(): Boolean {
        if (result == null) return false
        reviewed = true
        savedStateHandle[KEY_REVIEWED] = true
        return true
    }

    private fun stepFrame(delta: Int) {
        val frames = timeline
        if (frames.isEmpty()) return
        val currentPos = frames.indexOfFirst { it.frameIndex == currentFrame }.let { exact ->
            if (exact >= 0) exact else {
                val nearest = frames.indexOfFirst { it.frameIndex > currentFrame }
                if (nearest > 0) nearest - 1 else 0
            }
        }
        val nextPos = (currentPos + delta).coerceIn(0, frames.lastIndex)
        val target = frames[nextPos]
        setCurrentFrame(target.frameIndex, target.timestampUs)
    }

    private fun persist() {
        savedStateHandle[KEY_START] = startUs
        savedStateHandle[KEY_FINISH] = finishUs
        savedStateHandle[KEY_CURRENT_FRAME] = currentFrame
        savedStateHandle[KEY_CURRENT_FRAME_US] = currentFrameTimestampUs
        savedStateHandle[KEY_REVIEWED] = reviewed
        savedStateHandle[KEY_SLOW_MOTION] = slowMotion
    }

    private companion object {
        const val KEY_START = "review.startUs"
        const val KEY_FINISH = "review.finishUs"
        const val KEY_CURRENT_FRAME = "review.currentFrame"
        const val KEY_CURRENT_FRAME_US = "review.currentFrameUs"
        const val KEY_REVIEWED = "review.reviewed"
        const val KEY_SLOW_MOTION = "review.slowMotion"
        const val KEY_SUGGESTED_START = "review.suggestedStartUs"
        const val KEY_SUGGESTED_FINISH = "review.suggestedFinishUs"
        const val KEY_DISTANCE_M = "review.distanceM"
    }
}
