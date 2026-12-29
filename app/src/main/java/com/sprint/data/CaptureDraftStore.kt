package com.sprint.data

import com.sprint.camera.RecordedVideo
import com.sprint.core.measurement.TimingConfig
import com.sprint.ui.capture.CaptureDraftSaveException
import com.sprint.ui.capture.CaptureDraftSaver
import com.sprint.ui.capture.CaptureFinishReason
import com.sprint.ui.capture.SavedCaptureDraft
import kotlinx.coroutines.CancellationException
import java.util.UUID

class CaptureDraftStore(
    private val site: SiteTemplate,
    private val timing: TimingConfig,
    private val repository: SprintRepository,
    private val videoStore: VideoStore,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val configStore: DraftMeasurementConfigStore? = null,
) : CaptureDraftSaver {
    override suspend fun save(video: RecordedVideo, reason: CaptureFinishReason): SavedCaptureDraft {
        val id = idFactory()
        val finalized = videoStore.finalizeVideo(id, video.file)
        val snapshot = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = site.id,
                prepSeconds = timing.prepSeconds,
                windowSeconds = timing.windowSeconds,
                fps = video.frameRate,
                reason = reason.name,
                target = site.target,
                runUpMeters = site.runUpMeters,
                distanceMeters = site.distanceMeters,
                direction = site.direction,
                gates = site.gates,
                runUpCm = site.protocolKey.runUpCm,
                distanceMm = site.protocolKey.distanceMm,
                gatesVerified = true,
                updatedAtEpochMs = System.currentTimeMillis(),
                siteName = site.name,
                decelMeters = site.decelMeters,
                lensLabel = site.lensLabel,
                cameraId = site.cameraId,
                videoWidth = site.videoWidth,
                videoHeight = site.videoHeight,
                actualFps = video.frameRate.toDouble(),
            ),
        )
        runCatching { configStore?.write(id, snapshot) }
        try {
            repository.createDraft(
                protocol = site.protocolKey,
                videoUri = finalized.absolutePath,
                configSnapshotJson = snapshot,
                id = id,
            )
            val draft = if (reason == CaptureFinishReason.ManualStop) {
                repository.byId(id)
            } else {
                repository.markIncomplete(id)
            }
            return SavedCaptureDraft(
                draftId = id,
                videoPath = finalized.absolutePath,
                status = requireNotNull(draft).status,
            )
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            throw CaptureDraftSaveException(id, finalized.absolutePath, failure)
        }
    }
}
