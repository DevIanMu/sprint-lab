package com.sprint.camera

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Camera2ProbeTest {
    @Test
    fun backCameraCapabilitiesCanBeRead() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val capabilities = Camera2Probe(context).probe()

        assumeTrue("Device has no back camera", capabilities.any { it.displayName.startsWith("后置") })
        capabilities.forEach { capability ->
            println(
                "CAMERA_CAPABILITY id=${capability.id} name=${capability.displayName} " +
                    "focal=${capability.focalLengthsMm} normal=${capability.normalFps} " +
                    "highSpeed=${capability.highSpeed.map { it.label }}",
            )
        }
    }
}
