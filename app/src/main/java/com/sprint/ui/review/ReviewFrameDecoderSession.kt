package com.sprint.ui.review

import android.graphics.Bitmap
import com.sprint.analysis.CodecVideoFrameDecoder
import com.sprint.analysis.VideoFrame
import com.sprint.analysis.readVideoTimelineIndex
import com.sprint.core.measurement.FrameTime
import com.sprint.ui.components.OwnedResourceCache
import com.sprint.ui.components.deliverCachedLeaseHit
import com.sprint.ui.components.deliverResourceWithCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class LeasedFrame internal constructor(
    val frameIndex: Long,
    val timestampUs: Long,
    val bitmap: Bitmap,
    private val releaseLease: () -> Unit,
) {
    private val released = AtomicBoolean(false)

    fun release() {
        if (released.compareAndSet(false, true)) releaseLease()
    }
}

class ReviewFrameDecoderSession(
    private val videoPath: String,
    private val maxCacheSize: Int = 24,
    private val maxWidth: Int = 960,
) {
    private class CachedFrame(val bitmap: Bitmap, val timestampUs: Long)

    private val cache = OwnedResourceCache<Long, CachedFrame>(maxCacheSize) { cached ->
        if (!cached.bitmap.isRecycled) cached.bitmap.recycle()
    }
    private val decodeMutex = Mutex()
    private val decoderStateLock = Any()
    private val timelineMutex = Mutex()
    private val latestRequestSeq = AtomicLong(0L)
    private val closed = AtomicBoolean(false)

    @Volatile
    private var cachedTimeline: List<FrameTime>? = null
    private var decoder: CodecVideoFrameDecoder? = null
    private var lastDecodedGlobalIndex: Long = -1L

    suspend fun loadTimeline(): List<FrameTime> = withContext(Dispatchers.IO) {
        cachedTimeline?.let { return@withContext it }
        timelineMutex.withLock {
            cachedTimeline?.let { return@withLock it }
            if (closed.get()) return@withLock emptyList()
            val loaded = readVideoTimelineIndex(File(videoPath))
            if (loaded.isNotEmpty()) cachedTimeline = loaded
            loaded
        }
    }

    suspend fun leaseFrame(targetFrameIndex: Long): LeasedFrame? {
        if (targetFrameIndex < 0L) return null
        val requestSeq = latestRequestSeq.incrementAndGet()
        return deliverResourceWithCleanup(
            releaseOnFailure = { leased: LeasedFrame -> leased.release() },
        ) { onAcquired ->
            if (closed.get()) return@deliverResourceWithCleanup null
            leaseCached(targetFrameIndex, onAcquired)?.let { return@deliverResourceWithCleanup it }

            val timeline = loadTimeline()
            val availableTarget = if (timeline.isEmpty()) {
                targetFrameIndex
            } else {
                targetFrameIndex.coerceAtMost(timeline.lastIndex.toLong())
            }
            decodeMutex.withLock {
                currentCoroutineContext().ensureActive()
                if (closed.get()) return@withLock null
                leaseCached(availableTarget, onAcquired)?.let { return@withLock it }
                if (latestRequestSeq.get() != requestSeq) return@withLock null
                decodeTarget(availableTarget, timeline, requestSeq, onAcquired)
            }
        }
    }

    private suspend fun decodeTarget(
        targetFrameIndex: Long,
        timeline: List<FrameTime>,
        requestSeq: Long,
        onAcquired: (LeasedFrame) -> Unit,
    ): LeasedFrame? {
        val active = decoder
        val strategy = chooseDecodeStrategy(
            targetIndex = targetFrameIndex,
            cachedIndices = emptySet(),
            lastDecodedGlobalIndex = lastDecodedGlobalIndex.takeIf { it >= 0L },
            hasOpenDecoder = active != null,
        )
        if (strategy == DecodeStepStrategy.FORWARD_SEQUENTIAL && active != null) {
            return decodeForward(active, targetFrameIndex, requestSeq, onAcquired)
        }

        closeDecoder()
        val targetPtsUs = if (targetFrameIndex == 0L) {
            0L
        } else {
            timeline.getOrNull(targetFrameIndex.coerceAtMost(timeline.lastIndex.coerceAtLeast(0).toLong()).toInt())?.timestampUs
        }

        if (targetFrameIndex > 0L && targetPtsUs != null) {
            val seeked = seekAndDecodeByPts(targetPtsUs, targetFrameIndex, timeline.size, requestSeq, onAcquired)
            if (seeked != null || latestRequestSeq.get() != requestSeq || closed.get()) return seeked
            closeDecoder()
        }

        val sequentialDecoder = openDecoder(0L) ?: return null
        return decodeForward(sequentialDecoder, targetFrameIndex, requestSeq, onAcquired)
    }

    private suspend fun seekAndDecodeByPts(
        targetPtsUs: Long,
        targetFrameIndex: Long,
        timelineSize: Int,
        requestSeq: Long,
        onAcquired: (LeasedFrame) -> Unit,
    ): LeasedFrame? {
        val active = openDecoder(targetPtsUs) ?: return null
        var steps = 0
        val maxSteps = maxOf(timelineSize + 16, 32)
        try {
            while (steps < maxSteps) {
                currentCoroutineContext().ensureActive()
                if (closed.get() || latestRequestSeq.get() != requestSeq) return null
                val frame = nextPreview(active) ?: return null
                steps += 1
                if (frame.timestampUs >= targetPtsUs) {
                    if (frame.timestampUs == targetPtsUs) {
                        lastDecodedGlobalIndex = targetFrameIndex
                        return cacheWinningFrame(frame, targetFrameIndex, onAcquired)
                    }
                    frame.close()
                    return null
                }
                frame.close()
            }
            return null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            closeDecoder()
            throw failure
        }
    }

    private suspend fun decodeForward(
        active: CodecVideoFrameDecoder,
        targetFrameIndex: Long,
        requestSeq: Long,
        onAcquired: (LeasedFrame) -> Unit,
    ): LeasedFrame? {
        try {
            while (lastDecodedGlobalIndex < targetFrameIndex) {
                currentCoroutineContext().ensureActive()
                if (closed.get() || latestRequestSeq.get() != requestSeq) return null
                val nextIndex = lastDecodedGlobalIndex + 1L
                if (nextIndex < targetFrameIndex) {
                    val skippedPts = skipNext(active) ?: break
                    if (skippedPts < 0L) break
                    lastDecodedGlobalIndex = nextIndex
                } else {
                    val winning = nextPreview(active) ?: break
                    lastDecodedGlobalIndex = nextIndex
                    return cacheWinningFrame(winning, targetFrameIndex, onAcquired)
                }
            }
            if (lastDecodedGlobalIndex == targetFrameIndex) {
                return leaseCached(targetFrameIndex, onAcquired)
            }
            return lastDecodedGlobalIndex.takeIf { it >= 0L }?.let { lastAvailable ->
                leaseCached(lastAvailable, onAcquired)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            closeDecoder()
            throw failure
        }
    }

    private suspend fun cacheWinningFrame(
        frame: VideoFrame,
        frameIndex: Long,
        onAcquired: (LeasedFrame) -> Unit,
    ): LeasedFrame? {
        cache.put(frameIndex, CachedFrame(frame.bitmap, frame.timestampUs))
        return leaseCached(frameIndex, onAcquired)
    }

    private suspend fun leaseCached(
        frameIndex: Long,
        onAcquired: (LeasedFrame) -> Unit,
    ): LeasedFrame? = deliverCachedLeaseHit(
        acquireLease = { cache.acquire(frameIndex) },
        wrap = { cached, releaseFn ->
            LeasedFrame(frameIndex, cached.timestampUs, cached.bitmap, releaseFn)
        },
        onAcquired = onAcquired,
    )

    private fun nextPreview(active: CodecVideoFrameDecoder): VideoFrame? = synchronized(decoderStateLock) {
        if (closed.get() || decoder !== active) null else active.nextPreview(maxWidth)
    }

    private fun skipNext(active: CodecVideoFrameDecoder): Long? = synchronized(decoderStateLock) {
        if (closed.get() || decoder !== active) null else active.skipNextFrame()
    }

    private fun openDecoder(startPtsUs: Long): CodecVideoFrameDecoder? {
        val created = CodecVideoFrameDecoder(File(videoPath), startPtsUs = startPtsUs)
        synchronized(decoderStateLock) {
            if (closed.get()) {
                runCatching { created.close() }
                return null
            }
            decoder = created
            lastDecodedGlobalIndex = -1L
        }
        return created
    }

    private fun closeDecoder() {
        synchronized(decoderStateLock) {
            runCatching { decoder?.close() }
            decoder = null
            lastDecodedGlobalIndex = -1L
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        latestRequestSeq.incrementAndGet()
        cache.close()
        closeDecoder()
    }
}
