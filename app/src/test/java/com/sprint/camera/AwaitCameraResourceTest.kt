package com.sprint.camera

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AwaitCameraResourceTest {

    @Test
    fun `success hands resource to caller without closing it`() = runBlocking {
        val got = awaitCameraResource<String>(close = { fail("Resource must not close on success") }) { success, _ ->
            success("device")
        }

        assertEquals("device", got)
    }

    @Test
    fun `success after cancellation closes resource exactly once`() = runBlocking {
        val closed = mutableListOf<String>()
        lateinit var lateSuccess: (String) -> Unit
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitCameraResource<String>(close = { device -> closed += device }) { success, _ ->
                lateSuccess = success
            }
        }

        job.cancelAndJoin()
        // The camera callback arrives after the coroutine was cancelled: the resource must
        // be closed by the onCancellation handler instead of being handed to a dead coroutine.
        lateSuccess("device")

        assertEquals(listOf("device"), closed)
        assertTrue(job.isCancelled)
    }

    @Test
    fun `failure propagates to caller`() = runBlocking {
        val failure = IllegalStateException("open failed")

        val result = runCatching {
            awaitCameraResource<Any>(close = { fail("Nothing to close on failure") }) { _, onFailure ->
                onFailure(failure)
            }
        }

        assertEquals("open failed", result.exceptionOrNull()!!.message)
    }

    @Test
    fun `failure after cancellation is ignored and does not throw in callback`() = runBlocking {
        lateinit var lateFailure: (Throwable) -> Unit
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitCameraResource<Any>(close = { fail("Nothing was handed over") }) { _, onFailure ->
                lateFailure = onFailure
            }
        }

        job.cancelAndJoin()
        lateFailure(IllegalStateException("late error"))

        assertTrue(job.isCancelled)
    }

    @Test
    fun `successful resume without cancellation keeps resource open even after await returns`() = runBlocking {
        val closed = mutableListOf<String>()
        val deferred = async {
            awaitCameraResource<String>(close = { closed += it }) { success, _ -> success("device") }
        }

        assertEquals("device", deferred.await())
        assertTrue(closed.isEmpty())
    }
}
