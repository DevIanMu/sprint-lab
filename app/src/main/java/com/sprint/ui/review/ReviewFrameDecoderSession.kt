package com.sprint.ui.review

import android.graphics.Bitmap
import com.sprint.analysis.CodecVideoFrameDecoder
import com.sprint.analysis.copyScaledBitmap
import com.sprint.ui.components.OwnedResourceCache
import com.sprint.ui.components.deliverResourceWithCleanup
import com.sprint.ui.components.deliverCachedLeaseHit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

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
    private val maxCacheSize: Int = 6,
    private val maxWidth: Int = 960,
) {
    private class CachedFrame(val bitmap: Bitmap, val timestampUs: Long)

    private val lock = Mutex()
    private val cache = OwnedResourceCache<Long, CachedFrame>(maxCacheSize) { cached ->
        if (!cached.bitmap.isRecycled) cached.bitmap.recycle()
    }
    private val decoderLock = Any()
    private var decoder: CodecVideoFrameDecoder? = null
    private var lastDecodedIndex: Long = -1L
    private val closed = AtomicBoolean(false)

    suspend fun leaseFrame(targetFrameIndex: Long): LeasedFrame? {
        if (targetFrameIndex < 0L) return null
        return deliverResourceWithCleanup(
            releaseOnFailure = { leased: LeasedFrame -> leased.release() },
        ) { onAcquired ->
            if (closed.get()) return@deliverResourceWithCleanup null
            lock.withLock {
                if (closed.get()) return@withLock null
                val cachedHit = deliverCachedLeaseHit(
                    acquireLease = { cache.acquire(targetFrameIndex) },
                    wrap = { cached, releaseFn ->
                        LeasedFrame(targetFrameIndex, cached.timestampUs, cached.bitmap, releaseFn)
                    },
                    onAcquired = onAcquired,
                )
                if (cachedHit != null) return@withLock cachedHit

                val active = openDecoderFor(targetFrameIndex)
                while (lastDecodedIndex < targetFrameIndex && !closed.get()) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val frame = try {
                        synchronized(decoderLock) {
                            if (closed.get()) null else active.next()
                        }
                    } catch (failure: Throwable) {
                        runCatching { active.close() }
                        if (decoder === active) decoder = null
                        throw failure
                    } ?: break
                    frame.use { vf ->
                        lastDecodedIndex = vf.index
                        cache.put(vf.index, CachedFrame(copyScaledBitmap(vf.bitmap, maxWidth), vf.timestampUs))
                    }
                    if (lastDecodedIndex >= targetFrameIndex) break
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (closed.get()) return@withLock null
                val lease = cache.acquire(targetFrameIndex) ?: return@withLock null
                val cached = lease.value
                val leased = LeasedFrame(targetFrameIndex, cached.timestampUs, cached.bitmap) { lease.release() }
                onAcquired(leased)
                leased
            }
        }
    }

    private fun openDecoderFor(frameIndex: Long): CodecVideoFrameDecoder {
        val existing = decoder
        if (existing != null && frameIndex >= lastDecodedIndex) return existing
        synchronized(decoderLock) {
            runCatching { decoder?.close() }
            decoder = null
        }
        cache.clear()
        lastDecodedIndex = -1L
        val created = CodecVideoFrameDecoder(File(videoPath))
        synchronized(decoderLock) {
            if (closed.get()) {
                runCatching { created.close() }
                throw IllegalStateException("Session closed")
            }
            decoder = created
        }
        return created
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        cache.close()
        synchronized(decoderLock) {
            runCatching { decoder?.close() }
            decoder = null
        }
    }
}
