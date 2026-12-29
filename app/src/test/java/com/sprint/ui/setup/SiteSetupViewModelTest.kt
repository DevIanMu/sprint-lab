package com.sprint.ui.setup

import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.TimingConfig
import com.sprint.core.measurement.interpolateCrossing
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.data.SiteTemplateCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteSetupViewModelTest {
    @Test
    fun `capabilities update preserves edits identity and resolves camera`() {
        val vm = SiteSetupViewModel()
        val originalId = vm.uiState.value.templateId
        vm.setTemplateName("保留这次编辑")
        vm.updateRunUp(42.5)
        vm.moveGate(GateRole.START, 0.03f, 0f)
        val editedGates = vm.uiState.value.gates
        val capability = com.sprint.camera.CameraCapability(
            id = "camera-1",
            displayName = "后置主摄",
            focalLengthsMm = listOf(4.2f),
            sizes = listOf(com.sprint.camera.VideoSize(1920, 1080)),
            normalFps = listOf(com.sprint.camera.FpsRange(30, 30), com.sprint.camera.FpsRange(60, 60)),
            highSpeed = emptyList(),
        )

        vm.updateCapabilities(listOf(capability))

        assertEquals(originalId, vm.uiState.value.templateId)
        assertEquals("保留这次编辑", vm.uiState.value.templateName)
        assertEquals(42.5, vm.uiState.value.runUpMeters, 0.0001)
        assertEquals(editedGates, vm.uiState.value.gates)
        assertEquals("camera-1", vm.uiState.value.captureResolution.config?.cameraId)
        assertEquals("后置主摄", vm.uiState.value.lensLabel)
    }

    @Test
    fun `global site session prep and window obey session over site over global`() {
        val vm = SiteSetupViewModel(initialGlobalTiming = TimingConfig(60, 60))

        assertEquals(60, vm.effectiveTiming.value.prepSeconds)
        assertTrue(vm.setGlobalPrep("75"))
        assertTrue(vm.setGlobalWindow("45"))
        assertEquals(75, vm.globalTiming.value.prepSeconds)
        assertEquals(75, vm.siteTiming.value.prepSeconds)
        assertEquals(75, vm.effectiveTiming.value.prepSeconds)
        assertEquals(45, vm.effectiveTiming.value.windowSeconds)

        assertTrue(vm.setSitePrep("50"))
        assertTrue(vm.setSiteWindow("80"))
        assertEquals(50, vm.siteTiming.value.prepSeconds)
        assertEquals(80, vm.siteTiming.value.windowSeconds)
        assertEquals(75, vm.globalTiming.value.prepSeconds)
        assertEquals(45, vm.globalTiming.value.windowSeconds)
        assertEquals(50, vm.effectiveTiming.value.prepSeconds)
        assertEquals(80, vm.effectiveTiming.value.windowSeconds)

        assertTrue(vm.setSessionPrep("90"))
        assertTrue(vm.setSessionWindow("100"))
        assertEquals(90, vm.sessionTiming.value.prepSeconds)
        assertEquals(100, vm.sessionTiming.value.windowSeconds)
        assertEquals(90, vm.effectiveTiming.value.prepSeconds)
        assertEquals(100, vm.effectiveTiming.value.windowSeconds)

        assertEquals(50, vm.siteTiming.value.prepSeconds)
        assertEquals(80, vm.siteTiming.value.windowSeconds)
        assertEquals(75, vm.globalTiming.value.prepSeconds)
        assertEquals(45, vm.globalTiming.value.windowSeconds)

        vm.clearSessionOverride()
        assertEquals(50, vm.effectiveTiming.value.prepSeconds)
        assertEquals(80, vm.effectiveTiming.value.windowSeconds)

        assertFalse(vm.setSessionPrep("3"))
        assertFalse(vm.setSiteWindow("abc"))
        assertFalse(vm.setGlobalPrep("-1"))
        assertEquals(50, vm.effectiveTiming.value.prepSeconds)
        assertEquals(80, vm.effectiveTiming.value.windowSeconds)
    }

    @Test
    fun `switching direction flips endpoints and keeps start before finish along new direction`() {
        val original = GatePair(
            start = com.sprint.core.measurement.Gate(Point(0.3f, 0.8f), Point(0.3f, 0.2f)),
            finish = com.sprint.core.measurement.Gate(Point(0.7f, 0.8f), Point(0.7f, 0.2f)),
        )
        val vm = SiteSetupViewModel(initialGates = original)
        assertEquals(RunningDirection.LeftToRight, vm.uiState.value.direction)

        vm.toggleDirection()
        val rtl = vm.uiState.value.gates
        assertEquals(RunningDirection.RightToLeft, vm.uiState.value.direction)
        assertEquals(original.finish.b, rtl.start.a)
        assertEquals(original.finish.a, rtl.start.b)
        assertEquals(original.start.b, rtl.finish.a)
        assertEquals(original.start.a, rtl.finish.b)

        val before = com.sprint.core.measurement.TimedPoint(0, 0L, Point(0.85f, 0.5f))
        val afterStart = com.sprint.core.measurement.TimedPoint(1, 1_000_000L, Point(0.62f, 0.5f))
        val afterFinish = com.sprint.core.measurement.TimedPoint(2, 2_000_000L, Point(0.2f, 0.5f))
        val startCross = interpolateCrossing(rtl.start, before, afterStart)
        val finishCross = interpolateCrossing(rtl.finish, afterStart, afterFinish)
        assertNotNull("RTL runner must cross start gate from positive to negative side", startCross)
        assertNotNull("RTL runner must cross finish gate after start", finishCross)

        vm.toggleDirection()
        assertEquals(RunningDirection.LeftToRight, vm.uiState.value.direction)
        assertEquals(original, vm.uiState.value.gates)
    }

    @Test
    fun `gate drag and numeric adjustment update normalized video coordinates within bounds`() {
        val vm = SiteSetupViewModel()
        val initialStart = vm.uiState.value.gates.start

        vm.moveGate(GateRole.START, dxNorm = 0.1f, dyNorm = -0.05f)
        val dragged = vm.uiState.value.gates.start
        assertEquals(initialStart.a.x + 0.1f, dragged.a.x, 0.0001f)
        assertEquals(initialStart.a.y - 0.05f, dragged.a.y, 0.0001f)
        assertEquals(initialStart.b.y - dragged.b.y, initialStart.a.y - dragged.a.y, 0.0001f)

        vm.moveGate(GateRole.START, dxNorm = 5f, dyNorm = 5f)
        val clamped = vm.uiState.value.gates.start
        assertTrue(clamped.a.x <= 0.95f && clamped.a.y <= 0.95f)
        assertTrue(clamped.b.x <= 0.95f && clamped.b.y <= 0.95f)

        assertTrue(vm.setGateCenterXPercent(GateRole.START, 25.0))
        assertEquals(0.25f, vm.uiState.value.gates.start.midpointX(), 0.0001f)
        assertFalse(vm.setGateCenterXPercent(GateRole.START, 140.0))

        val beforeA = vm.uiState.value.gates.finish.a
        val beforeB = vm.uiState.value.gates.finish.b
        vm.dragEndpoint(GateRole.FINISH, endpointA = true, dxNorm = 0.06f, dyNorm = 0f)
        assertEquals(beforeA.x + 0.06f, vm.uiState.value.gates.finish.a.x, 0.0001f)
        assertEquals(beforeB, vm.uiState.value.gates.finish.b)
    }

    @Test
    fun `gate angle numeric adjustment rotates endpoints around center`() {
        val vm = SiteSetupViewModel()
        val original = vm.uiState.value.gates.start
        val originalLength = kotlin.math.hypot(
            (original.b.x - original.a.x).toDouble(),
            (original.b.y - original.a.y).toDouble(),
        )

        assertEquals(0f, gateAngleDegrees(original), 0.0001f)
        assertTrue(vm.setGateAngleDegrees(GateRole.START, 12.0))

        val rotated = vm.uiState.value.gates.start
        val rotatedLength = kotlin.math.hypot(
            (rotated.b.x - rotated.a.x).toDouble(),
            (rotated.b.y - rotated.a.y).toDouble(),
        )
        assertEquals(12f, gateAngleDegrees(rotated), 0.0001f)
        assertEquals((original.a.x + original.b.x) / 2f, (rotated.a.x + rotated.b.x) / 2f, 0.0001f)
        assertEquals(originalLength, rotatedLength, 0.0001)
        assertFalse(vm.setGateAngleDegrees(GateRole.START, Double.NaN))
        assertFalse(vm.setGateAngleDegrees(GateRole.START, 100.0))
    }

    @Test
    fun `crossing or too close gates block silent template save`() {
        val vm = SiteSetupViewModel()
        assertTrue(vm.uiState.value.gateValidation.isValid)
        assertNotNull(vm.buildTemplate("标准场地"))

        vm.setGateCenterXPercent(GateRole.START, 50.0)
        vm.setGateCenterXPercent(GateRole.FINISH, 52.0)
        assertFalse(vm.uiState.value.gateValidation.isValid)
        assertTrue(vm.uiState.value.gateValidation.warnings.isNotEmpty())
        assertNull("invalid gates must not silently build a savable template", vm.buildTemplate("坏场地"))
    }

    @Test
    fun `max speed protocol defaults runUp to 30m and template codec round trips`() {
        val vm = SiteSetupViewModel()
        vm.setTarget(TestTarget.MaxSpeed)
        assertEquals(30.0, vm.uiState.value.runUpMeters, 0.001)
        assertTrue(vm.updateDistance(7.5))
        assertTrue(vm.updateDecel(20.0))
        assertEquals(7500, vm.buildTemplate("训练场")!!.protocolKey.distanceMm)
        assertEquals(3000, vm.buildTemplate("训练场")!!.protocolKey.runUpCm)

        val template = SiteTemplate(
            id = "site-1",
            name = "体育场\t弯道 1",
            target = TestTarget.MaxSpeed,
            runUpMeters = 30.0,
            distanceMeters = 7.5,
            decelMeters = 20.0,
            prepSeconds = 45,
            windowSeconds = 70,
            cameraId = "0",
            lensLabel = "主摄 1×",
            videoWidth = 1920,
            videoHeight = 1080,
            fps = 60,
            direction = RunningDirection.RightToLeft,
            gates = vm.uiState.value.gates,
            referenceImagePath = "/data/local/ref.jpg",
            updatedAtEpochMs = 12345L,
        )
        val decoded = SiteTemplateCodec.decodeList(SiteTemplateCodec.encodeList(listOf(template)))
        assertEquals(listOf(template), decoded)
        assertEquals(template.protocolKey, decoded.first().protocolKey)
    }
}

private fun com.sprint.core.measurement.Gate.midpointX(): Float = (a.x + b.x) / 2f
