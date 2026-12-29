package com.sprint.analysis

import java.io.Closeable

interface VideoFrameDecoder : Closeable {
    fun next(): VideoFrame?
    val actualFrameRate: Double?
}
