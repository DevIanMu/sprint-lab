package com.sprint.ui.analysis

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sprint.analysis.AnalysisResult
import com.sprint.analysis.AnalysisStage
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.ui.review.ReviewPolicy
import kotlinx.coroutines.CancellationException

data class AnalysisUiState(
    val videoPath: String,
    val draftId: String?,
    val phase: Phase,
    val currentStage: AnalysisStage = AnalysisStage.ReadingVideo,
    val visitedStages: List<AnalysisStage> = listOf(AnalysisStage.ReadingVideo),
    val processedFrames: Long = 0L,
    val result: AnalysisResult? = null,
    val selectedTrackId: Long? = null,
    val errorMessage: String? = null,
    val initialCaptureWarning: String? = null,
    val gatesVerified: Boolean = false,
    val generation: Long = 0L,
) {
    enum class Phase { Running, Success, Failed, Cancelled }

    val candidates: List<AttemptCandidate> get() = result?.candidates.orEmpty()
    val selectedCandidate: AttemptCandidate? get() = candidates.firstOrNull { it.trackId == selectedTrackId }
    val confirmEnabled: Boolean get() = phase == Phase.Success && selectedCandidate != null && gatesVerified
    val selectionNeedsReview: Boolean get() = ReviewPolicy.requiresReview(selectedCandidate)

    fun exclusionSummary(): String {
        val r = result ?: return "反向轨迹排除摘要暂不可用"
        val otherCount = (r.allTrackCount - r.candidates.size - r.discardedReverseTrackIds.size).coerceAtLeast(0)
        return "已排除 ${r.discardedReverseTrackIds.size} 条反向通过轨迹（不计入候选，仅作排除摘要）；另有 $otherCount 条局部或非冲刺轨迹仅作干扰记录"
    }
}

sealed interface SelectionDestination {
    data class ToResult(val candidate: AttemptCandidate, val reviewed: Boolean) : SelectionDestination
    data class ToReview(
        val startUs: Long?,
        val finishUs: Long?,
        val currentFrame: Long,
        val currentFrameUs: Long,
        val suggestedStartUs: Long?,
        val suggestedFinishUs: Long?,
        val trackId: Long?,
        val lowConfidence: Boolean,
    ) : SelectionDestination
}

class DraftAnalysisController(
    videoPath: String,
    initialDraftId: String? = null,
    initialCaptureWarning: String? = null,
    initialState: AnalysisUiState? = null,
) {
    var state: AnalysisUiState by mutableStateOf(
        initialState ?: AnalysisUiState(
            videoPath = videoPath,
            draftId = initialDraftId,
            phase = AnalysisUiState.Phase.Running,
            initialCaptureWarning = initialCaptureWarning,
        ),
    )
        private set

    private val generationLock = Any()
    private var currentGeneration = 0L
    private var cancelledThroughGeneration = 0L

    fun isGenerationActive(generation: Long): Boolean = synchronized(generationLock) {
        isGenerationActiveLocked(generation)
    }

    fun isCurrentResultGeneration(generation: Long): Boolean = isGenerationActive(generation)

    private fun isGenerationActiveLocked(generation: Long): Boolean =
        generation == currentGeneration && generation > cancelledThroughGeneration

    suspend fun runAnalysis(
        gatesVerified: Boolean = false,
        execute: suspend (onProgress: (AnalysisStage, Long) -> Unit) -> AnalysisResult,
    ): AnalysisUiState {
        val gen: Long
        synchronized(generationLock) {
            currentGeneration += 1
            gen = currentGeneration
            state = AnalysisUiState(
                videoPath = state.videoPath,
                draftId = state.draftId,
                phase = AnalysisUiState.Phase.Running,
                currentStage = AnalysisStage.ReadingVideo,
                visitedStages = listOf(AnalysisStage.ReadingVideo),
                processedFrames = 0L,
                result = null,
                selectedTrackId = null,
                errorMessage = null,
                initialCaptureWarning = state.initialCaptureWarning,
                gatesVerified = gatesVerified,
                generation = gen,
            )
        }
        try {
            val analysis = execute { stage, frames ->
                synchronized(generationLock) {
                    if (!isGenerationActiveLocked(gen)) throw CancellationException("Analysis superseded or cancelled")
                    val visited = (state.visitedStages + stage)
                        .distinct()
                        .sortedBy { AnalysisStage.entries.indexOf(it) }
                    state = state.copy(
                        currentStage = stage,
                        visitedStages = visited,
                        processedFrames = maxOf(state.processedFrames, frames),
                        generation = gen,
                    )
                }
            }
            synchronized(generationLock) {
                if (!isGenerationActiveLocked(gen)) return state
                val suggestedTrack = analysis.candidates.singleOrNull()?.trackId
                state = state.copy(
                    phase = AnalysisUiState.Phase.Success,
                    result = analysis,
                    selectedTrackId = suggestedTrack,
                    errorMessage = null,
                    generation = gen,
                )
                return state
            }
        } catch (cancelledException: CancellationException) {
            synchronized(generationLock) {
                if (gen == currentGeneration) {
                    state = state.copy(
                        phase = AnalysisUiState.Phase.Cancelled,
                        errorMessage = "分析已取消：原视频完整保留，未写入成绩，可重试分析或人工选帧",
                        generation = gen,
                    )
                }
                return state
            }
        } catch (failure: Throwable) {
            val detail = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
            synchronized(generationLock) {
                if (gen == currentGeneration) {
                    state = state.copy(
                        phase = AnalysisUiState.Phase.Failed,
                        errorMessage = "$detail。原视频已保留，未生成任何成绩，可重试分析或全人工选帧",
                        selectedTrackId = null,
                        generation = gen,
                    )
                }
                return state
            }
        }
    }

    fun cancel() {
        synchronized(generationLock) {
            cancelledThroughGeneration = currentGeneration
            if (state.generation <= cancelledThroughGeneration && state.phase == AnalysisUiState.Phase.Running) {
                state = state.copy(
                    phase = AnalysisUiState.Phase.Cancelled,
                    errorMessage = "分析已取消：原视频完整保留，未写入成绩，可重试分析或人工选帧",
                )
            }
        }
    }

    fun applyRecomputedResult(analysis: AnalysisResult): AnalysisUiState = synchronized(generationLock) {
        if (state.phase == AnalysisUiState.Phase.Running || !state.gatesVerified) return@synchronized state
        currentGeneration += 1
        val generation = currentGeneration
        state = state.copy(
            phase = AnalysisUiState.Phase.Success,
            result = analysis,
            selectedTrackId = analysis.candidates.singleOrNull()?.trackId
                ?: state.selectedTrackId?.takeIf { id -> analysis.candidates.any { it.trackId == id } },
            errorMessage = null,
            generation = generation,
        )
        state
    }

    fun selectCandidate(trackId: Long) {
        if (state.phase != AnalysisUiState.Phase.Success) return
        if (state.candidates.none { it.trackId == trackId }) return
        state = state.copy(selectedTrackId = trackId)
    }

    fun confirmSelectionTarget(): SelectionDestination? {
        if (!state.gatesVerified) return null
        val candidate = state.selectedCandidate ?: return null
        if (state.phase != AnalysisUiState.Phase.Success) return null
        return if (ReviewPolicy.requiresReview(candidate)) {
            SelectionDestination.ToReview(
                startUs = candidate.start.timestampUs,
                finishUs = candidate.finish.timestampUs,
                currentFrame = candidate.start.frameBefore,
                currentFrameUs = candidate.start.timestampUs,
                suggestedStartUs = candidate.start.timestampUs,
                suggestedFinishUs = candidate.finish.timestampUs,
                trackId = candidate.trackId,
                lowConfidence = true,
            )
        } else {
            SelectionDestination.ToResult(candidate, reviewed = false)
        }
    }

    fun noneOfTheAboveTarget(): SelectionDestination.ToReview {
        val reference = state.selectedCandidate ?: state.candidates.firstOrNull()
        return SelectionDestination.ToReview(
            startUs = null,
            finishUs = null,
            currentFrame = 0L,
            currentFrameUs = state.result?.frameTimeline?.firstOrNull()?.timestampUs ?: 0L,
            suggestedStartUs = reference?.start?.timestampUs,
            suggestedFinishUs = reference?.finish?.timestampUs,
            trackId = reference?.trackId,
            lowConfidence = true,
        )
    }

    fun failWithMessage(message: String) {
        state = state.copy(
            phase = AnalysisUiState.Phase.Failed,
            errorMessage = "$message。原视频路径已保留，未生成成绩，可重试或人工选帧",
        )
    }

}
