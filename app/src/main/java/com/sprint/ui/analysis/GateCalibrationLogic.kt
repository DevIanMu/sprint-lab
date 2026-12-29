package com.sprint.ui.analysis

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.data.RunningDirection
import com.sprint.ui.setup.SiteSetupViewModel
import com.sprint.ui.setup.validateGates
import com.sprint.ui.setup.validateGates

object GateCalibrationLogic {
    private const val MIN_COORD = 0.05f
    private const val MAX_COORD = 0.95f

    fun shiftGate(gate: Gate, dx: Float, dy: Float): Gate {
        if (!dx.isFinite() || !dy.isFinite()) return gate
        val minX = minOf(gate.a.x, gate.b.x)
        val maxX = maxOf(gate.a.x, gate.b.x)
        val minY = minOf(gate.a.y, gate.b.y)
        val maxY = maxOf(gate.a.y, gate.b.y)
        val loDx = (MIN_COORD - minX).coerceAtMost(MAX_COORD - maxX)
        val hiDx = (MIN_COORD - minX).coerceAtLeast(MAX_COORD - maxX)
        val loDy = (MIN_COORD - minY).coerceAtMost(MAX_COORD - maxY)
        val hiDy = (MIN_COORD - minY).coerceAtLeast(MAX_COORD - maxY)
        val appliedDx = dx.coerceIn(loDx, hiDx)
        val appliedDy = dy.coerceIn(loDy, hiDy)
        return Gate(
            a = Point((gate.a.x + appliedDx).coerceIn(MIN_COORD, MAX_COORD), (gate.a.y + appliedDy).coerceIn(MIN_COORD, MAX_COORD)),
            b = Point((gate.b.x + appliedDx).coerceIn(MIN_COORD, MAX_COORD), (gate.b.y + appliedDy).coerceIn(MIN_COORD, MAX_COORD)),
        )
    }

    fun shiftSelectedGate(gates: GatePair, isStartGate: Boolean, dx: Float, dy: Float): GatePair =
        if (isStartGate) gates.copy(start = shiftGate(gates.start, dx, dy))
        else gates.copy(finish = shiftGate(gates.finish, dx, dy))
}

data class GateCalibrationSaveCheck(
    val allowed: Boolean,
    val reasons: List<String>,
)

fun validateGateCalibrationForSave(
    frameLoaded: Boolean,
    gates: GatePair,
    direction: RunningDirection,
): GateCalibrationSaveCheck {
    val reasons = mutableListOf<String>()
    if (!frameLoaded) reasons += "参考视频帧尚未解码完成，不能确认门线快照"
    val geometry = validateGates(gates, direction)
    if (!geometry.isValid) reasons += geometry.warnings
    return GateCalibrationSaveCheck(allowed = reasons.isEmpty(), reasons = reasons)
}

fun shouldProceedWithCalibratedConfig(
    dbRowExisted: Boolean,
    sidecarWritten: Boolean,
    dbSnapshotSynced: Boolean,
): Boolean = sidecarWritten && (!dbRowExisted || dbSnapshotSynced)
