package com.sprint.camera

const val HIGH_SPEED_FPS_THRESHOLD = 120

fun isHighSpeedCapture(fps: Int): Boolean = fps >= HIGH_SPEED_FPS_THRESHOLD

fun CameraCapability.selectTargetFpsRange(fps: Int): FpsRange {
    require(fps > 0) { "fps must be positive, was $fps" }
    require(!isHighSpeedCapture(fps)) {
        "fps=$fps requires a high-speed mode, not a normal AE range"
    }
    return normalFps.firstOrNull { it.min == fps && it.max == fps }
        ?: throw IllegalArgumentException(
            "Camera $id has no fixed AE range min==max==$fps; variable ranges cannot " +
                "guarantee the requested frame rate. Available: $normalFps",
        )
}

fun CameraCapability.selectHighSpeedMode(size: VideoSize, fps: Int): HighSpeedMode {
    require(isHighSpeedCapture(fps)) {
        "fps=$fps is below the high-speed threshold ($HIGH_SPEED_FPS_THRESHOLD)"
    }
    return highSpeed.firstOrNull { it.size == size && it.range.min == fps && it.range.max == fps }
        ?: throw IllegalArgumentException(
            "Camera $id has no fixed high-speed mode ${size.width}x${size.height} " +
                "min==max==$fps; variable ranges cannot guarantee the requested frame rate. " +
                "Available: ${highSpeed.map { it.label }}",
        )
}
