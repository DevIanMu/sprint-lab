package com.sprint.ui.components

import com.sprint.ui.capture.CameraPermissionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPermissionGateTest {
    @Test
    fun `real camera preview requests denied permission once automatically`() {
        assertTrue(
            shouldAutoRequestCameraPermission(
                autoRequestEnabled = true,
                state = CameraPermissionState.Denied,
                alreadyRequested = false,
            ),
        )
    }

    @Test
    fun `automatic request does not repeat after denial or when already granted`() {
        assertFalse(
            shouldAutoRequestCameraPermission(
                autoRequestEnabled = true,
                state = CameraPermissionState.Denied,
                alreadyRequested = true,
            ),
        )
        assertFalse(
            shouldAutoRequestCameraPermission(
                autoRequestEnabled = true,
                state = CameraPermissionState.Granted,
                alreadyRequested = false,
            ),
        )
    }

    @Test
    fun `placeholder preview does not trigger automatic system permission dialog`() {
        assertFalse(
            shouldAutoRequestCameraPermission(
                autoRequestEnabled = false,
                state = CameraPermissionState.Denied,
                alreadyRequested = false,
            ),
        )
    }
}
