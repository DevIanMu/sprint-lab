package com.sprint.ui.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportConfirmReadinessTest {
    private val start = GroundAnchor(0.12f, 0.78f, 9L, 300_000L, "AutoFoot", "左脚踝")
    private val finish = GroundAnchor(0.80f, 0.78f, 31L, 1_033_000L, "ManualTap")

    private fun evaluate(
        isFootMode: Boolean = true,
        startA: GroundAnchor? = null,
        finishA: GroundAnchor? = null,
        manualEdit: Boolean = false,
        footBusy: Boolean = false,
        closing: Boolean = false,
        frameLoaded: Boolean = true,
        aligned: Boolean = true,
        geomValid: Boolean = true,
        warnings: List<String> = emptyList(),
    ) = evaluateImportConfirmReadiness(
        isFootAnchorMode = isFootMode,
        startAnchor = startA,
        finishAnchor = finishA,
        manualGateEdit = manualEdit,
        footDetectBusy = footBusy,
        confirmClosingEngine = closing,
        frameLoaded = frameLoaded,
        frameAligned = aligned,
        gateValidationIsValid = geomValid,
        gateValidationWarnings = warnings,
    )

    @Test
    fun footAnchorsDerivedGatesReadyWithFootCrossingProvenance() {
        val r = evaluate(startA = start, finishA = finish)
        assertTrue(r.ready)
        assertEquals("FootCrossingPositions", r.anchorMethod)
        assertEquals(listOf(300_000L, 1_033_000L), r.anchorTimestampsUs)
        assertEquals(null, r.blockedReason)
    }

    @Test
    fun manualGateDragWithoutFootAnchorsIsReadyAndMarkedManual() {
        val r = evaluate(manualEdit = true)
        assertTrue(r.ready)
        assertEquals("ManualGateAdjustment", r.anchorMethod)
        assertTrue(r.anchorTimestampsUs.isEmpty())
    }

    @Test
    fun manualEditAfterDerivedAnchorsDoesNotClaimFootCrossingMethod() {
        val r = evaluate(startA = start, finishA = finish, manualEdit = true)
        assertTrue(r.ready)
        assertEquals("ManualGateAdjustment", r.anchorMethod)
        assertTrue(r.anchorTimestampsUs.isEmpty())
    }

    @Test
    fun untouchedFootModeWithoutAnchorsOrManualEditIsBlockedWithActionableReason() {
        val r = evaluate()
        assertFalse(r.ready)
        val reason = r.blockedReason ?: ""
        assertTrue(reason.contains("门线") || reason.contains("脚"))
        assertTrue(reason.contains("拖") || reason.contains("①起点"))
    }

    @Test
    fun frameUnalignedBlocksEvenWithAnchors() {
        val r = evaluate(startA = start, finishA = finish, aligned = false)
        assertFalse(r.ready)
        assertTrue((r.blockedReason ?: "").contains("对齐"))
    }

    @Test
    fun invalidGeometrySurfacesFirstWarning() {
        val r = evaluate(startA = start, finishA = finish, geomValid = false, warnings = listOf("起点门线应位于终点左侧"))
        assertFalse(r.ready)
        assertTrue((r.blockedReason ?: "").contains("起点门线应位于终点左侧"))
    }

    @Test
    fun busyStatesAreBlocked() {
        assertFalse(evaluate(startA = start, finishA = finish, footBusy = true).ready)
        assertFalse(evaluate(startA = start, finishA = finish, closing = true).ready)
        assertFalse(evaluate(startA = start, finishA = finish, frameLoaded = false).ready)
    }

    @Test
    fun directFirstFrameModeAllowsValidGatesAsManualFirstFrame() {
        val r = evaluate(isFootMode = false)
        assertTrue(r.ready)
        assertEquals("ManualFirstFrame", r.anchorMethod)
        assertTrue(r.anchorTimestampsUs.isEmpty())
    }
}
