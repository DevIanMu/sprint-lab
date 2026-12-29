package com.sprint.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SprintAnalyzerTest {
    @Test
    fun realSampleReturnsTwoForwardCandidatesAndNoReverseCandidates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val sample = copyRealVideoSampleOrSkip(instrumentation)

        try {
            MediaPipePoseEngine(instrumentation.targetContext).use { pose ->
                val result = SprintAnalyzer(
                    decoderFactory = { CodecVideoFrameDecoder(sample) },
                    pose = pose,
                ).analyze(
                    gates = GatePair(
                        Gate(Point(0.2f, 1f), Point(0.2f, 0f)),
                        Gate(Point(0.8f, 1f), Point(0.8f, 0f)),
                    ),
                    distanceM = 5.0,
                )

                assertEquals(2, result.candidates.size)
                assertEquals(2, result.candidates.map { it.trackId }.distinct().size)
                assertEquals(0, result.discardedReverseTrackIds.size)
                assertTrue(result.allTrackCount >= 2)
                assertTrue(result.warnings.isEmpty())
                assertTrue(result.actualFrameRate == null || result.actualFrameRate!! > 0)
                assertTrue(result.candidates.all { it.finish.timestampUs > it.start.timestampUs })
            }
        } finally {
            sample.delete()
        }
    }
}
