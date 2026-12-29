package com.sprint.analysis

import android.content.Context
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.sprint.core.measurement.Point

class MediaPipePoseEngine(context: Context) : PoseEngine {
    private val validator = VideoTimestampValidator()
    private val landmarker = PoseLandmarker.createFromOptions(
        context.applicationContext,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(MODEL_ASSET)
                    .build(),
            )
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(4)
            .setMinPoseDetectionConfidence(MIN_CONFIDENCE)
            .setMinPosePresenceConfidence(MIN_CONFIDENCE)
            .setMinTrackingConfidence(MIN_CONFIDENCE)
            .build(),
    )
    private val releaseGate = FrameReleaseGate(landmarker::close)

    @Synchronized
    override fun detect(frame: VideoFrame): List<PoseObservation> {
        val timestampMs = frameTimestampMs(frame.timestampUs)
        validator.accept(timestampMs)
        BitmapImageBuilder(frame.bitmap).build().use { image ->
            val result = landmarker.detectForVideo(image, timestampMs)
            return result.landmarks().mapIndexed { trackHint, pose ->
                val landmarks = pose.map { landmark ->
                    HipLandmark(
                        Point(landmark.x(), landmark.y()),
                        landmark.visibility().orElse(0f),
                    )
                }
                poseObservation(
                    trackHint = trackHint,
                    left = landmarks[LEFT_HIP],
                    right = landmarks[RIGHT_HIP],
                    boundingBox = visibleBoundingBox(landmarks),
                )
            }
        }
    }

    @Synchronized
    override fun close() = releaseGate.close()

    private companion object {
        const val MODEL_ASSET = "pose_landmarker_lite.task"
        const val LEFT_HIP = 23
        const val RIGHT_HIP = 24
        const val MIN_CONFIDENCE = 0.5f
    }
}
