package com.sprint.analysis

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

fun estimateMeasuredFrameRateFromTimestampsUs(timestampsUs: List<Long>): Double? {
    if (timestampsUs.size < 2) return null
    val positiveDeltas = timestampsUs.zipWithNext { previous, current -> current - previous }
        .filter { it > 0L }
    if (positiveDeltas.isEmpty()) return null

    val sorted = positiveDeltas.sorted()
    val middle = sorted.size / 2
    val medianDt = if (sorted.size % 2 == 1) {
        sorted[middle].toDouble()
    } else {
        sorted[middle - 1].toDouble() / 2.0 + sorted[middle].toDouble() / 2.0
    }
    val kept = positiveDeltas.filter { it.toDouble() in 0.5 * medianDt..2.5 * medianDt }
    val selected = if (kept.isNotEmpty()) kept else positiveDeltas
    val sumUs = selected.fold(0.0) { sum, delta -> sum + delta.toDouble() }
    if (sumUs <= 0.0 || !sumUs.isFinite()) return null
    val measured = selected.size * 1_000_000.0 / sumUs
    return measured.takeIf { it.isFinite() && it > 0.0 }
}

data class VideoTimingProbeResult(
    val measuredFps: Double?,
    val nominalFps: Double?,
    val durationUs: Long?,
    val videoWidth: Int?,
    val videoHeight: Int?,
    val rotationDegrees: Int,
    val sampledFrameCount: Int,
)

fun probeImportedVideo(file: File): VideoTimingProbeResult {
    val extractor = MediaExtractor()
    val timestampsUs = mutableListOf<Long>()
    var nominalFps: Double? = null
    var durationUs: Long? = null
    var rawWidth: Int? = null
    var rawHeight: Int? = null
    var rotationDegrees = 0
    try {
        extractor.setDataSource(file.absolutePath)
        var selectedFormat: MediaFormat? = null
        for (trackIndex in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(trackIndex)
            val mime = runCatching { format.getString(MediaFormat.KEY_MIME) }.getOrNull()
            if (mime?.startsWith("video/") == true) {
                extractor.selectTrack(trackIndex)
                selectedFormat = format
                break
            }
        }
        selectedFormat?.let { format ->
            nominalFps = format.readFrameRate()
            durationUs = format.readLongSafely(MediaFormat.KEY_DURATION)
            rawWidth = format.readIntSafely(MediaFormat.KEY_WIDTH)
            rawHeight = format.readIntSafely(MediaFormat.KEY_HEIGHT)
            val rawRotation = format.readIntSafely(MediaFormat.KEY_ROTATION) ?: 0
            rotationDegrees = ((rawRotation % 360) + 360) % 360

            var firstSampleUs: Long? = null
            while (timestampsUs.size < 3_000) {
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) break
                val first = firstSampleUs ?: sampleTimeUs.also { firstSampleUs = it }
                if (sampleTimeUs - first > 60_000_000L) break
                timestampsUs += sampleTimeUs
                if (timestampsUs.size >= 3_000 || !extractor.advance()) break
            }
        }
    } catch (_: Exception) {
    } finally {
        extractor.release()
    }

    val swapDimensions = rotationDegrees % 180 != 0
    return VideoTimingProbeResult(
        measuredFps = estimateMeasuredFrameRateFromTimestampsUs(timestampsUs),
        nominalFps = nominalFps,
        durationUs = durationUs,
        videoWidth = if (swapDimensions) rawHeight else rawWidth,
        videoHeight = if (swapDimensions) rawWidth else rawHeight,
        rotationDegrees = rotationDegrees,
        sampledFrameCount = timestampsUs.size,
    )
}

private fun MediaFormat.readFrameRate(): Double? {
    if (!containsKey(MediaFormat.KEY_FRAME_RATE)) return null
    val value = runCatching { getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
        .recoverCatching { getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
        .getOrNull()
    return value?.takeIf { it.isFinite() && it > 0.0 }
}

private fun MediaFormat.readLongSafely(key: String): Long? =
    if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null

private fun MediaFormat.readIntSafely(key: String): Int? =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null
