package com.sprint.ui.components

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DeliverResourceCleanupTest {
    private class Tracked(val id: String, val releases: AtomicInteger)

    @Test
    fun `cancel after resource created before return releases resource and rethrows cancellation`() = runBlocking {
        val releases = AtomicInteger(0)
        var resourceRef: Tracked? = null
        lateinit var selfJob: Job

        val deferred = async {
            selfJob = currentCoroutineContext().job
            deliverResourceWithCleanup(
                beforeReturnHook = { selfJob.cancel() },
                releaseOnFailure = { r -> r.releases.incrementAndGet() },
                producer = { onAcquired ->
                    val tracked = Tracked("lease", releases)
                    onAcquired(tracked)
                    resourceRef = tracked
                    tracked
                },
            )
        }

        var threwCancellation = false
        try {
            deferred.await()
        } catch (_: CancellationException) {
            threwCancellation = true
        }
        assertTrue("expected CancellationException to propagate, not value delivery", threwCancellation)
        assertNotNull(resourceRef)
        assertEquals("undelivered resource must be released exactly once", 1, releases.get())
    }

    @Test
    fun `normal delivery transfers ownership without releasing`() = runBlocking {
        val releases = AtomicInteger(0)
        val result = deliverResourceWithCleanup(
            releaseOnFailure = { r -> r.releases.incrementAndGet() },
            producer = { onAcquired ->
                val t = Tracked("ok", releases)
                onAcquired(t)
                t
            },
        )
        assertNotNull(result)
        assertEquals(0, releases.get())
    }

    @Test
    fun `producer failure after partial acquire releases once and propagates`() = runBlocking {
        val releases = AtomicInteger(0)
        var threw = false
        try {
            deliverResourceWithCleanup<Tracked>(
                releaseOnFailure = { r -> r.releases.incrementAndGet() },
                producer = { onAcquired ->
                    onAcquired(Tracked("partial", releases))
                    throw IllegalStateException("boom during decode")
                },
            )
        } catch (e: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(1, releases.get())
    }
}
