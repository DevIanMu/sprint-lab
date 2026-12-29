package com.sprint.analysis

import android.app.Instrumentation
import org.junit.Assume.assumeTrue
import java.io.File

internal const val REAL_VIDEO_SAMPLE_NAME = "sprint_two_candidates.mp4"

internal fun copyRealVideoSampleOrSkip(instrumentation: Instrumentation): File {
    val context = instrumentation.context
    val assets = context.assets.list("")?.toList().orEmpty()
    assumeTrue("No real video sample is bundled", REAL_VIDEO_SAMPLE_NAME in assets)
    val sample = File.createTempFile(
        "sprint-two-candidates-",
        ".mp4",
        instrumentation.targetContext.cacheDir,
    )
    try {
        context.assets.open(REAL_VIDEO_SAMPLE_NAME).use { input ->
            sample.outputStream().use { output -> input.copyTo(output) }
        }
        return sample
    } catch (failure: Throwable) {
        sample.delete()
        throw failure
    }
}
