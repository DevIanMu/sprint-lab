package com.sprint.analysis

import com.google.mediapipe.tasks.vision.core.RunningMode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sprint.ui.review.ReviewFrameDecoderSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SeekAndFootIntegrationTest {
    private var foregroundActivity: androidx.test.core.app.ActivityScenario<com.sprint.MainActivity>? = null

    @org.junit.Before
    fun launchForegroundActivity() {
        foregroundActivity = androidx.test.core.app.ActivityScenario.launch(com.sprint.MainActivity::class.java)
        Thread.sleep(1_000L)
    }

    @org.junit.After
    fun closeForegroundActivity() {
        foregroundActivity?.close()
        foregroundActivity = null
    }



    private fun managedSampleOrSkip(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "videos")
        val files = dir.listFiles { file -> file.isFile && file.extension.equals("mp4", true) && file.length() > 0L }
        assumeTrue("No managed video present on device for seek integration check", !files.isNullOrEmpty())
        return files!!.sortedBy { it.length() }.first()
    }

    private fun sequentialGroundTruth(file: File): List<Pair<Long, Long>> =
        CodecVideoFrameDecoder(file).use { decoder ->
            buildList {
                while (true) {
                    val frame = decoder.next() ?: break
                    frame.use { add(it.index to it.timestampUs) }
                }
            }
        }

    @Test
    fun seekSessionMatchesSequentialPtsAcrossJumpsAndReusesCache(): Unit = runBlocking {
        val file = managedSampleOrSkip()
        val expected = sequentialGroundTruth(file)
        assertTrue(expected.size >= 3)

        val session = ReviewFrameDecoderSession(file.absolutePath, maxWidth = 960)
        try {
            val timeline = session.loadTimeline()
            assertEquals(expected.size, timeline.size)
            for (i in expected.indices) {
                assertEquals(i.toLong(), timeline[i].frameIndex)
                assertEquals(expected[i].second, timeline[i].timestampUs)
            }

            val jumpTargets = listOf(0L, (expected.size - 1).toLong(), (expected.size / 2).toLong(), 1L)
            for (target in jumpTargets) {
                val lease = session.leaseFrame(target)
                assertTrue("Expected frame for target $target", lease != null)
                lease!!
                try {
                    assertEquals(target, lease.frameIndex)
                    assertEquals(expected[target.toInt()].second, lease.timestampUs)
                    assertFalse(lease.bitmap.isRecycled)
                    assertTrue(lease.bitmap.width in 1..960)
                } finally {
                    lease.release()
                }
            }

            val cachedTarget = jumpTargets.last()
            val first = session.leaseFrame(cachedTarget)
            val second = session.leaseFrame(cachedTarget)
            assertTrue(first != null && second != null)
            try {
                assertEquals(first!!.timestampUs, second!!.timestampUs)
                assertTrue("Expected same cached bitmap instance on repeated lease", first.bitmap === second.bitmap)
            } finally {
                first?.release()
                second?.release()
            }

            session.close()
            session.close()
        } finally {
            runCatching { session.close() }
        }
    }

    @Test
    fun imageModePoseEngineAllowsArbitraryOrderAndMapsFootLandmarksSafely(): Unit = runBlocking {
        val file = managedSampleOrSkip()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val frames = mutableListOf<com.sprint.analysis.VideoFrame>()
        try {
            CodecVideoFrameDecoder(file).use { decoder ->
                var count = 0
                while (count < 12) {
                    val frame = decoder.nextPreview(960) ?: break
                    frames += frame
                    count++
                }
            }
            assumeTrue("Sample too short", frames.size >= 3)
            val a = frames[1]
            val b = frames[0]
            MediaPipePoseEngine(context, runningMode = RunningMode.IMAGE, numPoses = 4).use { engine ->
                val results = listOf(
                    engine.detect(VideoFrame(a.index, 900_000L, a.bitmap)),
                    engine.detect(VideoFrame(b.index, 100_000L, b.bitmap)),
                    engine.detect(VideoFrame(a.index, 50_000L, a.bitmap)),
                )
                assertFalse("IMAGE detect must not recycle caller bitmap a", a.bitmap.isRecycled)
                assertFalse("IMAGE detect must not recycle caller bitmap b", b.bitmap.isRecycled)
                for (observations in results) {
                    for (obs in observations) {
                        val feet = obs.feet ?: continue
                        val points = listOfNotNull(feet.leftAnkle, feet.rightAnkle, feet.leftHeel, feet.rightHeel, feet.leftFootIndex, feet.rightFootIndex)
                        for (p in points) {
                            assertTrue(p.x.isFinite() && p.y.isFinite())
                            assertTrue(p.x in -0.5f..1.5f && p.y in -0.5f..1.5f)
                        }
                    }
                }
                engine.close()
            }
        } finally {
            frames.forEach { runCatching { it.close() } }
        }
    }

    @Test
    fun pipelinedAnalyzerMatchesSequentialOnRealVideoAndMediaPipe() {
        val file = managedSampleOrSkip()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gates = com.sprint.core.measurement.GatePair(
            start = com.sprint.core.measurement.Gate(
                com.sprint.core.measurement.Point(0.12f, 0.85f),
                com.sprint.core.measurement.Point(0.12f, 0.2f),
            ),
            finish = com.sprint.core.measurement.Gate(
                com.sprint.core.measurement.Point(0.85f, 0.85f),
                com.sprint.core.measurement.Point(0.85f, 0.2f),
            ),
        )

        fun runSequential(): AnalysisResult {
            val sequentialSessionFactory = {
                val decoder = CodecVideoFrameDecoder(file)
                val pose = MediaPipePoseEngine(context)
                object : AnalysisSession {
                    override val actualFrameRate: Double? get() = decoder.actualFrameRate
                    override fun next(): AnalyzedFrame? {
                        val frame = decoder.next() ?: return null
                        return frame.use {
                            AnalyzedFrame(it.index, it.timestampUs, pose.detect(it))
                        }
                    }
                    override fun close() {
                        runCatching { decoder.close() }
                        runCatching { pose.close() }
                    }
                }
            }
            return SprintAnalyzer(sessionFactory = sequentialSessionFactory).analyze(gates, 5.0)
        }

        val seq = runSequential()
        val pipe = MediaPipePoseEngine(context).use { pose ->
            SprintAnalyzer(
                decoderFactory = { CodecVideoFrameDecoder(file) },
                pose = pose,
            ).analyze(gates, 5.0)
        }

        assertEquals(seq.frameTimeline, pipe.frameTimeline)
        assertEquals(seq.trackSamples.size, pipe.trackSamples.size)
        assertEquals(seq.candidates.map { Triple(it.trackId, it.start.timestampUs, it.finish.timestampUs) },
            pipe.candidates.map { Triple(it.trackId, it.start.timestampUs, it.finish.timestampUs) })
        assertEquals(seq.discardedReverseTrackIds, pipe.discardedReverseTrackIds)
        assertEquals(seq.warnings, pipe.warnings)
    }
}
