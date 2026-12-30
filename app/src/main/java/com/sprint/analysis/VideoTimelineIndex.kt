package com.sprint.analysis

import android.media.MediaExtractor
import android.media.MediaFormat
import com.sprint.core.measurement.FrameTime
import java.io.File

fun buildPresentationTimeline(rawSamplePtsUs: List<Long>): List<FrameTime> =
    rawSamplePtsUs.sorted().mapIndexed { index, timestampUs ->
        FrameTime(index.toLong(), timestampUs)
    }

fun readVideoTimelineIndex(file: File): List<FrameTime> {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        for (trackIndex in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("video/")) continue
            extractor.selectTrack(trackIndex)
            val rawPts = ArrayList<Long>()
            while (true) {
                val timestampUs = extractor.sampleTime
                if (timestampUs < 0L) break
                rawPts.add(timestampUs)
                if (!extractor.advance()) break
            }
            return buildPresentationTimeline(rawPts)
        }
        return emptyList()
    } finally {
        extractor.release()
    }
}
