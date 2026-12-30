package com.sprint.analysis

import android.content.Context
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.sprint.core.measurement.Point

class MediaPipePoseEngine(
    context: Context,
    private val runningMode: RunningMode = RunningMode.VIDEO,
    numPoses: Int = 4,
) : PoseEngine {
    private val validator = VideoTimestampValidator()
    private val landmarker = PoseLandmarker.createFromOptions(
        context.applicationContext,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(MODEL_ASSET)
                    .build(),
            )
            .setRunningMode(runningMode)
            .setNumPoses(numPoses)
            .setMinPoseDetectionConfidence(MIN_CONFIDENCE)
            .setMinPosePresenceConfidence(MIN_CONFIDENCE)
            .setMinTrackingConfidence(MIN_CONFIDENCE)
            .build(),
    )
    private val releaseGate = FrameReleaseGate(landmarker::close)
    private var closed = false

    @Synchronized
    override fun detect(frame: VideoFrame): List<PoseObservation> {
        check(!closed) { "MediaPipePoseEngine is closed" }
        check(!frame.bitmap.isRecycled) { "Cannot run pose detection on a recycled bitmap" }
        val timestampMs = frameTimestampMs(frame.timestampUs)
        if (runningMode == RunningMode.VIDEO) validator.accept(timestampMs)
        val image = BitmapImageBuilder(frame.bitmap).build()
        val result = if (runningMode == RunningMode.VIDEO) {
            landmarker.detectForVideo(image, timestampMs)
        } else {
            landmarker.detect(image)
        }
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
                feet = buildFootLandmarks(
                    leftAnkle = landmarks[LEFT_ANKLE],
                    rightAnkle = landmarks[RIGHT_ANKLE],
                    leftHeel = landmarks[LEFT_HEEL],
                    rightHeel = landmarks[RIGHT_HEEL],
                    leftFootIndex = landmarks[LEFT_FOOT_INDEX],
                    rightFootIndex = landmarks[RIGHT_FOOT_INDEX],
                ),
            )
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        releaseGate.close()
    }

    private companion object {
        const val MODEL_ASSET = "pose_landmarker_lite.task"
        const val LEFT_HIP = 23
        const val RIGHT_HIP = 24
        const val LEFT_ANKLE = 27
        const val RIGHT_ANKLE = 28
        const val LEFT_HEEL = 29
        const val RIGHT_HEEL = 30
        const val LEFT_FOOT_INDEX = 31
        const val RIGHT_FOOT_INDEX = 32
        const val MIN_CONFIDENCE = 0.5f
    }
}
