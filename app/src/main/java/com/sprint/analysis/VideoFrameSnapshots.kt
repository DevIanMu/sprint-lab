package com.sprint.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import com.sprint.core.measurement.FrameTime
import java.io.File

fun copyScaledBitmap(source: Bitmap, maxWidth: Int): Bitmap {
    val targetWidth = when {
        maxWidth <= 0 -> source.width
        source.width <= maxWidth -> source.width
        else -> maxWidth
    }
    val targetHeight = (source.height.toLong() * targetWidth / source.width.coerceAtLeast(1))
        .toInt()
        .coerceAtLeast(1)
    val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawBitmap(
        source,
        Rect(0, 0, source.width, source.height),
        Rect(0, 0, targetWidth, targetHeight),
        null,
    )
    return output
}

fun decodeFramesNearTimestamps(
    videoPath: String,
    targets: List<Pair<Long, Long>>,
    maxWidth: Int = 640,
): Map<Long, Bitmap> {
    if (targets.isEmpty()) return emptyMap()
    val file = File(videoPath)
    if (!file.isFile) return emptyMap()
    val results = linkedMapOf<Long, Bitmap>()
    val remaining = targets.associate { it.first to it.second }.toMutableMap()
    var lastFrameCopy: Bitmap? = null

    try {
        runCatching {
            CodecVideoFrameDecoder(file).use { decoder ->
                while (remaining.isNotEmpty()) {
                    val frame = decoder.next() ?: break
                    frame.use { vf ->
                        val previous = lastFrameCopy
                        lastFrameCopy = copyScaledBitmap(vf.bitmap, maxWidth)
                        previous?.recycle()

                        val it = remaining.entries.iterator()
                        while (it.hasNext()) {
                            val entry = it.next()
                            if (entry.value <= vf.timestampUs) {
                                results[entry.key] = copyScaledBitmap(vf.bitmap, maxWidth)
                                it.remove()
                            }
                        }
                    }
                }
            }
        }
        val tail = lastFrameCopy
        if (tail != null) {
            val it = remaining.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                results[entry.key] = copyScaledBitmap(tail, maxWidth)
                it.remove()
            }
        }
    } finally {
        lastFrameCopy?.let { tail -> runCatching { tail.recycle() } }
    }
    return results
}

fun decodeVideoTimelineTimestamps(videoPath: String): List<FrameTime> {
    val file = File(videoPath)
    if (!file.isFile) return emptyList()
    val out = ArrayList<FrameTime>()
    CodecVideoFrameDecoder(file).use { decoder ->
        while (true) {
            val frame = decoder.next() ?: break
            frame.use { vf ->
                out += FrameTime(vf.index, vf.timestampUs)
            }
        }
    }
    return out
}
