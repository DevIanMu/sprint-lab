package com.sprint.camera

data class CaptureResolution(
    val config: CaptureConfig?,
    val requestedFps: Int,
    val actualFps: Int?,
    val degraded: Boolean,
    val message: String?,
    val size: VideoSize,
)

fun resolveCaptureConfig(
    capability: CameraCapability?,
    requestedFps: Int,
    preferredSize: VideoSize = VideoSize(1920, 1080),
    stabilization: Boolean = false,
): CaptureResolution {
    if (capability == null || requestedFps <= 0) {
        return CaptureResolution(
            config = null,
            requestedFps = requestedFps,
            actualFps = null,
            degraded = false,
            message = if (capability == null) "尚未探测到可用镜头，无法锁定拍摄参数" else "请求帧率无效：$requestedFps fps",
            size = preferredSize,
        )
    }

    val sizes = (listOf(preferredSize) + capability.sizes.sortedByDescending { it.width.toLong() * it.height })
        .distinct()
    val normalFixed = capability.normalFps.filter { it.min == it.max }.map { it.max }.distinct().sorted()

    for (size in sizes) {
        val available = availableFixedFps(capability, size, normalFixed)
        if (requestedFps in available) {
            return CaptureResolution(
                config = CaptureConfig(capability.id, size, requestedFps, stabilization),
                requestedFps = requestedFps,
                actualFps = requestedFps,
                degraded = false,
                message = null,
                size = size,
            )
        }
    }

    for (size in sizes) {
        val available = availableFixedFps(capability, size, normalFixed)
        if (available.isNotEmpty()) {
            val chosen = available.minWith(compareBy({ kotlin.math.abs(it - requestedFps) }, { it }))
            val verb = if (chosen < requestedFps) "已降级为" else "已调整为"
            return CaptureResolution(
                config = CaptureConfig(capability.id, size, chosen, stabilization),
                requestedFps = requestedFps,
                actualFps = chosen,
                degraded = true,
                message = "请求 ${requestedFps} fps 不可用，$verb $chosen fps（${size.width}×${size.height}）",
                size = size,
            )
        }
    }

    return CaptureResolution(
        config = null,
        requestedFps = requestedFps,
        actualFps = null,
        degraded = false,
        message = "镜头 ${capability.displayName} 没有可锁定的固定帧率档位，请查看相机诊断",
        size = preferredSize,
    )
}

private fun availableFixedFps(
    capability: CameraCapability,
    size: VideoSize,
    normalFixed: List<Int>,
): List<Int> {
    val highSpeedFixed = capability.highSpeed
        .filter { it.size == size && it.range.min == it.range.max }
        .map { it.range.max }
    return (highSpeedFixed + normalFixed).distinct().sorted()
}

data class StorageAssessment(
    val isSufficient: Boolean,
    val requiredBytes: Long,
    val availableBytes: Long,
    val message: String?,
)

fun assessStorage(
    availableBytes: Long,
    size: VideoSize,
    fps: Int,
    windowSeconds: Int,
): StorageAssessment {
    val estimatedBytesPerSec = (size.width.toLong() * size.height * fps.coerceAtLeast(1) * 2L / 10L)
        .coerceAtLeast(8_000_000L)
    val estimatedVideoBytes = estimatedBytesPerSec / 8L * windowSeconds.coerceAtLeast(1)
    val minFreeBytes = 200L * 1024 * 1024
    val required = maxOf(minFreeBytes, (estimatedVideoBytes * 5 / 4) + 50L * 1024 * 1024)
    val sufficient = availableBytes >= required
    val mb = 1024L * 1024
    return StorageAssessment(
        isSufficient = sufficient,
        requiredBytes = required,
        availableBytes = availableBytes,
        message = if (sufficient) null else {
            "可用存储不足（约 ${availableBytes / mb} MB），本窗口至少需要 ${required / mb} MB。" +
                "请先清理旧视频或无用文件后再开始录像。"
        },
    )
}
