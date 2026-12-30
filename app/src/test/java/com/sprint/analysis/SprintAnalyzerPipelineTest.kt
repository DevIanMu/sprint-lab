package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class SprintAnalyzerPipelineTest {
    @Test
    fun `pipeline consumes fifo on caller thread and reports monotonic progress`() {
        val caller = Thread.currentThread()
        val producerThreads = ConcurrentLinkedQueue<Thread>()
        val consumerThreads = ConcurrentLinkedQueue<Thread>()
        val consumed = mutableListOf<Long>()
        val events = mutableListOf<Pair<AnalysisStage, Long>>()
        val input = (0L until 8L).toList()
        val iterator = input.iterator()

        val processed = consumePipelinedFrames(
            nextDecoded = {
                producerThreads += Thread.currentThread()
                if (iterator.hasNext()) iterator.next() else null
            },
            closeSession = { throw AssertionError("session must close through outer owner on success") },
            closeFrame = { },
            analyzeFrame = { frame ->
                consumerThreads += Thread.currentThread()
                AnalyzedFrame(frame, frame * 33_333L, emptyList())
            },
            onProgress = { stage, frames -> events += stage to frames },
            consume = { consumed += it.frameIndex },
        )

        assertEquals(input.size.toLong(), processed)
        assertEquals(input, consumed)
        assertTrue(producerThreads.isNotEmpty())
        assertTrue(producerThreads.all { it !== caller })
        assertTrue(consumerThreads.all { it === caller })
        assertTrue(events.map { it.first }.contains(AnalysisStage.ExtractingHips))
        assertTrue(events.map { it.first }.contains(AnalysisStage.TrackingPeople))
        assertEquals(events.map { it.second }, events.map { it.second }.sorted())
    }

    @Test
    fun `consumer failure closes session and releases every produced frame`() {
        val failure = IllegalStateException("inference failed")
        val created = ConcurrentLinkedQueue<Long>()
        val released = ConcurrentHashMap.newKeySet<Long>()
        val closeCalls = AtomicInteger()
        val next = AtomicLong()

        assertThrows(IllegalStateException::class.java) {
            consumePipelinedFrames(
                nextDecoded = { created += next.getAndIncrement(); created.last() },
                closeSession = { closeCalls.incrementAndGet() },
                closeFrame = { released += it },
                analyzeFrame = { frame ->
                    released += frame
                    if (frame >= 3L) throw failure
                    AnalyzedFrame(frame, frame * 10_000L, emptyList())
                },
                onProgress = { _, _ -> },
                consume = { },
            )
        }

        assertEquals(1, closeCalls.get())
        assertTrue(created.isNotEmpty())
        assertTrue(created.all { it in released })
    }

    @Test
    fun `producer failure propagates and drains owned frames`() {
        val failure = IllegalArgumentException("decode failed")
        val created = ConcurrentLinkedQueue<Long>()
        val released = ConcurrentHashMap.newKeySet<Long>()
        val closeCalls = AtomicInteger()
        val next = AtomicLong()

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            consumePipelinedFrames(
                nextDecoded = {
                    val value = next.getAndIncrement()
                    if (value >= 4L) throw failure
                    created += value
                    value
                },
                closeSession = { closeCalls.incrementAndGet() },
                closeFrame = { released += it },
                analyzeFrame = { frame ->
                    released += frame
                    AnalyzedFrame(frame, frame * 10_000L, emptyList())
                },
                onProgress = { _, _ -> },
                consume = { },
            )
        }

        assertSame(failure, thrown)
        assertEquals(1, closeCalls.get())
        assertTrue(created.all { it in released })
    }
}
