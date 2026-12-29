package com.sprint.ui.components

import com.sprint.ui.result.deliverResultEvidenceMap

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class HandoffCancellationTest {
    private class FakeBmp(val name: String, val recycled: AtomicInteger)

    @Test
    fun `cache hit cancelled after acquire before registration still releases cache lease`() = runBlocking {
        val recycled = AtomicInteger(0)
        val cache = OwnedResourceCache<String, FakeBmp>(maxEntries = 4) { bmp -> bmp.recycled.incrementAndGet() }
        val bmp = FakeBmp("cached", recycled)
        cache.put("k", bmp)
        lateinit var selfJob: Job

        val job = async {
            selfJob = currentCoroutineContext().job
            deliverResourceWithCleanup(
                beforeReturnHook = {},
                releaseOnFailure = { wrapper: Pair<String, () -> Unit> -> wrapper.second() },
            ) { onAcquired ->
                deliverCachedLeaseHit(
                    acquireLease = { cache.acquire("k") },
                    wrap = { value, release ->
                        // simulate cancellation after cache.acquire but before onAcquired/wrapper completion
                        selfJob.cancel()
                        Pair(value.name, release)
                    },
                    onAcquired = onAcquired,
                )
            }
        }

        var cancelled = false
        try { job.await() } catch (_: CancellationException) { cancelled = true }
        assertTrue(cancelled)
        assertEquals(0, recycled.get())

        // cache itself still holds its own ref (1); closing cache must recycle immediately only if lease released its ref
        cache.close()
        assertEquals("leaked lease would leave recycleCount=0 after cache.close", 1, recycled.get())
    }

    @Test
    fun `result evidence map cancelled before delivery recycles every decoded bitmap`() = runBlocking {
        val bmp1 = FakeBmp("start", AtomicInteger(0))
        val bmp2 = FakeBmp("finish", AtomicInteger(0))
        lateinit var selfJob: Job

        val job = async {
            selfJob = currentCoroutineContext().job
            deliverResultEvidenceMap(
                recycleValue = { b -> b.recycled.incrementAndGet() },
                decode = {
                    val map = mapOf(1L to bmp1, 2L to bmp2)
                    selfJob.cancel()
                    map
                },
            )
        }

        var cancelled = false
        try { job.await() } catch (_: CancellationException) { cancelled = true }
        assertTrue(cancelled)
        assertEquals(1, bmp1.recycled.get())
        assertEquals(1, bmp2.recycled.get())
    }
}
