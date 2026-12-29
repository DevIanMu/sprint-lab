package com.sprint.camera

data class VideoSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0)
    }
}

data class FpsRange(val min: Int, val max: Int) {
    init {
        require(min >= 0 && max > 0 && max >= min)
    }
}

data class HighSpeedMode(val size: VideoSize, val range: FpsRange) {
    val label: String
        get() = "${size.width}×${size.height} @ ${range.max} fps"
}

data class CameraCapability(
    val id: String,
    val displayName: String,
    val focalLengthsMm: List<Float>,
    val sizes: List<VideoSize>,
    val normalFps: List<FpsRange>,
    val highSpeed: List<HighSpeedMode>,
)
