package com.sprint.analysis

import android.graphics.Bitmap
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

class VideoFrame(
    val index: Long,
    val timestampUs: Long,
    val bitmap: Bitmap,
) : Closeable {
    private val releaseGate = FrameReleaseGate {
        if (!bitmap.isRecycled) bitmap.recycle()
    }

    override fun close() = releaseGate.close()
}

internal class FrameReleaseGate(private val release: () -> Unit) : Closeable {
    private val released = AtomicBoolean()

    override fun close() {
        if (released.compareAndSet(false, true)) release()
    }
}

class VideoTimestampValidator(private var previousMs: Long = -1) {
    fun accept(timestampMs: Long) {
        require(timestampMs > previousMs) { "VIDEO timestamps must strictly increase" }
        previousMs = timestampMs
    }
}

internal fun frameTimestampMs(timestampUs: Long): Long = timestampUs / 1_000
