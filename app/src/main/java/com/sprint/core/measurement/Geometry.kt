package com.sprint.core.measurement

data class Point(val x: Float, val y: Float)

data class Gate(val a: Point, val b: Point)

fun signedSide(gate: Gate, point: Point): Float =
    (gate.b.x - gate.a.x) * (point.y - gate.a.y) -
        (gate.b.y - gate.a.y) * (point.x - gate.a.x)

fun interpolateCrossing(
    gate: Gate,
    before: TimedPoint,
    after: TimedPoint,
): CrossingEvent? {
    val beforeSide = signedSide(gate, before.point)
    val afterSide = signedSide(gate, after.point)
    if (beforeSide >= 0 || afterSide < 0 || beforeSide == afterSide) return null

    val alpha = (-beforeSide / (afterSide - beforeSide)).toDouble()
    val timestamp = before.timestampUs +
        ((after.timestampUs - before.timestampUs) * alpha).toLong()
    return CrossingEvent(before.frameIndex, after.frameIndex, timestamp)
}
