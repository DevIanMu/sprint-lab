package com.sprint.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaPipePoseEngineTest {
    @Test
    fun realSampleProducesVisibleHipAndResourcesCloseIdempotently() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val sample = copyRealVideoSampleOrSkip(instrumentation)

        try {
            MediaPipePoseEngine(instrumentation.targetContext).use { engine ->
                var foundVisibleHip = false
                CodecVideoFrameDecoder(sample).use { decoder ->
                    while (!foundVisibleHip) {
                        val frame = decoder.next() ?: break
                        frame.use {
                            val observations = engine.detect(it)
                            foundVisibleHip = observations.any { observation ->
                                observation.leftHip != null || observation.rightHip != null
                            }
                        }
                    }
                }
                assertTrue("No visible hip in $REAL_VIDEO_SAMPLE_NAME", foundVisibleHip)
                engine.close()
            }
        } finally {
            sample.delete()
        }
    }
}
