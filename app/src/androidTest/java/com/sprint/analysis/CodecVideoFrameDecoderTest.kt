package com.sprint.analysis

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CodecVideoFrameDecoderTest {
    @Test
    fun realSampleDecodesEveryExtractorFrameInPresentationOrder() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val sample = copyRealVideoSampleOrSkip(instrumentation)

        try {
            val expectedFrameCount = countVideoSamples(sample)
            assertTrue("Real sample has no video frames", expectedFrameCount > 0)
            var previousTimestampUs = Long.MIN_VALUE
            var frameCount = 0
            CodecVideoFrameDecoder(sample).use { decoder ->
                while (true) {
                    val frame = decoder.next() ?: break
                    frame.use {
                        assertTrue(it.timestampUs > previousTimestampUs)
                        assertTrue(it.bitmap.width > 0 && it.bitmap.height > 0)
                        previousTimestampUs = it.timestampUs
                        frameCount++
                    }
                }
            }

            assertEquals("Decoded frame count differs from MediaExtractor", expectedFrameCount, frameCount)
        } finally {
            sample.delete()
        }
    }

    private fun countVideoSamples(sample: File): Int {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(sample.absolutePath)
            val videoTrack = (0 until extractor.trackCount).firstOrNull { trackIndex ->
                val mime = extractor.getTrackFormat(trackIndex).getString(MediaFormat.KEY_MIME)
                mime?.startsWith("video/") == true
            } ?: throw IllegalArgumentException("Real sample has no video track")
            extractor.selectTrack(videoTrack)
            var count = 0
            while (extractor.sampleTime >= 0) {
                count++
                extractor.advance()
            }
            return count
        } finally {
            extractor.release()
        }
    }
}
