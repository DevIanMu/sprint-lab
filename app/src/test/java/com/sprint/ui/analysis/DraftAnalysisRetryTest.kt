package com.sprint.ui.analysis

import com.sprint.analysis.AnalysisResult
import com.sprint.analysis.AnalysisStage
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.CrossingEvent
import com.sprint.core.measurement.SprintResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.isActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class DraftAnalysisRetryTest {
    private fun candidate(trackId: Long, startUs: Long) = AttemptCandidate(
        trackId = trackId,
        start = CrossingEvent(10L, 11L, startUs),
        finish = CrossingEvent(20L, 21L, startUs + 1_000_000L),
        confidence = 0.95f,
        result = SprintResult.fromDistance(10.0, startUs, startUs + 1_000_000L),
    )

    private fun resultFor(vararg candidates: AttemptCandidate) = AnalysisResult(
        candidates = candidates.toList(),
        allTrackCount = candidates.size,
        discardedReverseTrackIds = emptyList(),
        actualFrameRate = 60.0,
        warnings = emptyList(),
    )

    @Test
    fun `stale generation late progress and exception never overwrite newer completed state`() = runBlocking {
        val controller = DraftAnalysisController("/v/a.mp4")
        val releaseOld = kotlinx.coroutines.CompletableDeferred<Unit>()
        val oldStarted = kotlinx.coroutines.CompletableDeferred<Unit>()

        val oldJob = async {
            controller.runAnalysis(gatesVerified = true) { onProgress ->
                onProgress(AnalysisStage.ExtractingHips, 3L)
                oldStarted.complete(Unit)
                releaseOld.await()
                try {
                    onProgress(AnalysisStage.TrackingPeople, 999L)
                } catch (_: CancellationException) {
                    throw IllegalStateException("stale decoder failure after supersede")
                }
                resultFor(candidate(111L, 1_000_000L))
            }
        }

        assertTrue(withTimeout(3000) { oldStarted.await(); true })
        val newState = controller.runAnalysis(gatesVerified = true) { onProgress ->
            onProgress(AnalysisStage.ExtractingHips, 8L)
            resultFor(candidate(222L, 5_000_000L))
        }
        assertEquals(AnalysisUiState.Phase.Success, newState.phase)
        assertEquals(222L, newState.selectedTrackId)

        releaseOld.complete(Unit)
        withTimeout(3000) { oldJob.await() }

        assertEquals(AnalysisUiState.Phase.Success, controller.state.phase)
        assertEquals(222L, controller.state.selectedTrackId)
        assertEquals(222L, controller.state.result?.candidates?.single()?.trackId)
        assertEquals(null, controller.state.errorMessage)
        assertTrue(controller.state.processedFrames < 999L)
        assertTrue(controller.state.generation > newState.generation || controller.state.selectedTrackId == 222L)
    }

    @Test
    fun `cancelAll arriving at registration gap either invalidates request or cancels body`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val hookEntered = CountDownLatch(1)
        val allowExitHook = CountDownLatch(1)
        val bodyExecuted = java.util.concurrent.atomic.AtomicLong(0L)
        val bodyCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        var hookCalls = 0
        val runner = DraftAnalysisRetryRunner(scope, registrationHook = {
            if (hookCalls == 0) {
                hookCalls++
                hookEntered.countDown()
                allowExitHook.await(3, TimeUnit.SECONDS)
            }
        })

        try {
            val submitJob = runner.submit {
                bodyExecuted.incrementAndGet()
                try {
                    kotlinx.coroutines.awaitCancellation()
                } catch (cancelled: CancellationException) {
                    bodyCancelled.set(true)
                    throw cancelled
                }
            }
            assertTrue(hookEntered.await(3, TimeUnit.SECONDS))
            val cancelThread = Thread { runner.cancelAll() }
            cancelThread.start()
            Thread.sleep(50L)
            allowExitHook.countDown()
            cancelThread.join(3000L)

            kotlinx.coroutines.runBlocking {
                withTimeout(2000) { submitJob.join() }
            }
            if (bodyExecuted.get() > 0L) {
                assertTrue("if body started after cancelAll lost lock race, body must be cancelled by cancelAll", bodyCancelled.get())
            }
        } finally {
            allowExitHook.countDown()
            scope.cancel()
        }
    }

    @Test
    fun `rapid triple submit never lets superseded waiter break join chain`() {
        val controller = DraftAnalysisController("/v/a.mp4")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DraftAnalysisRetryRunner(scope)
        val events = Collections.synchronizedList(mutableListOf<String>())
        val startedA = CountDownLatch(1)

        try {
            runner.submit {
                try {
                    controller.runAnalysis(gatesVerified = true) {
                        events.add("openA")
                        startedA.countDown()
                        try {
                            while (coroutineContext.isActive) delay(5L)
                            throw CancellationException("cancelled")
                        } finally {
                            Thread.sleep(60L)
                            events.add("closeA")
                        }
                    }
                } catch (_: Throwable) {}
            }
            assertTrue(startedA.await(3, TimeUnit.SECONDS))
            val jobB = runner.submit {
                events.add("openB")
                controller.runAnalysis(gatesVerified = true) { resultFor(candidate(12L, 2_000_000L)) }
            }
            val jobC = runner.submit {
                events.add("openC")
                controller.runAnalysis(gatesVerified = true) { resultFor(candidate(33L, 9_000_000L)) }
            }

            kotlinx.coroutines.runBlocking {
                withTimeout(5000) {
                    jobB.join()
                    jobC.join()
                }
            }

            val list = events.toList()
            val closeA = list.indexOf("closeA")
            val openC = list.indexOf("openC")
            assertTrue("closeA must happen before openC: $list", closeA >= 0 && openC > closeA)
            val openB = list.indexOf("openB")
            if (openB >= 0) {
                assertTrue(openB > closeA && openB < openC)
            }
            assertEquals(33L, controller.state.selectedTrackId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `blocking first task cancel joined and resources closed before new retry creates decoder or pose`() {
        val controller = DraftAnalysisController("/v/a.mp4")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val runner = DraftAnalysisRetryRunner(scope)
        val events = Collections.synchronizedList(mutableListOf<String>())
        val started1 = CountDownLatch(1)
        val job1Finished = CountDownLatch(1)

        try {
            val job1 = runner.submit {
                try {
                    controller.runAnalysis(gatesVerified = true) { onProgress ->
                        events.add("open1-decoder-pose")
                        started1.countDown()
                        var frames = 0L
                        try {
                            while (coroutineContext.isActive) {
                                frames += 1
                                onProgress(AnalysisStage.ExtractingHips, frames)
                                delay(5L)
                            }
                            throw CancellationException("loop exited")
                        } catch (cancelled: CancellationException) {
                            Thread.sleep(100L)
                            events.add("close1-decoder-pose")
                            try { onProgress(AnalysisStage.TrackingPeople, 9999L) } catch (_: Throwable) {}
                            throw cancelled
                        }
                    }
                } finally {
                    job1Finished.countDown()
                }
            }

            assertTrue(started1.await(3, TimeUnit.SECONDS))
            val job2 = runner.submit {
                controller.runAnalysis(gatesVerified = true) { onProgress ->
                    events.add("open2-decoder-pose")
                    onProgress(AnalysisStage.ExtractingHips, 4L)
                    resultFor(candidate(22L, 8_000_000L))
                }
            }

            kotlinx.coroutines.runBlocking {
                withTimeout(5000) {
                    job2.join()
                    job1.join()
                }
            }

            assertTrue(job1Finished.await(2, TimeUnit.SECONDS))
            val snapshot = events.toList()
            val closeIdx = snapshot.indexOf("close1-decoder-pose")
            val open2Idx = snapshot.indexOf("open2-decoder-pose")
            assertTrue("expected close1 before open2, got $snapshot", closeIdx >= 0 && open2Idx > closeIdx)
            assertEquals(1, snapshot.count { it == "open2-decoder-pose" })
            assertEquals(AnalysisUiState.Phase.Success, controller.state.phase)
            assertEquals(22L, controller.state.selectedTrackId)
            assertEquals(4L, controller.state.processedFrames)
            assertTrue(job1.isCompleted)
        } finally {
            scope.cancel()
        }
    }
}
