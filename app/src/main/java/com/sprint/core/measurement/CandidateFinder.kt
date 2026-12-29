package com.sprint.core.measurement

class CandidateFinder(
    private val gates: GatePair,
    private val distanceM: Double,
    private val minConfidence: Float = 0.5f,
    private val minSpeedMps: Double = 3.0,
    private val maxGapFrames: Long = 3,
) {
    fun find(samples: List<PoseSample>): List<AttemptCandidate> = samples
        .sortedWith(compareBy<PoseSample> { it.timed.timestampUs }.thenBy { it.trackId })
        .groupBy { it.trackId }
        .mapNotNull { (trackId, track) ->
            findForTrack(trackId, track.sortedBy { it.timed.timestampUs })
        }

    private fun findForTrack(trackId: Long, track: List<PoseSample>): AttemptCandidate? {
        var previous: PoseSample? = null
        var start: CrossingEvent? = null
        val confidences = mutableListOf<Float>()

        for (current in track) {
            if (!current.confidence.isFinite() || current.confidence < minConfidence) continue
            confidences += current.confidence
            val prev = previous
            if (prev != null && current.timed.frameIndex - prev.timed.frameIndex <= maxGapFrames) {
                if (start == null) {
                    start = interpolateCrossing(gates.start, prev.timed, current.timed)
                } else {
                    val finish = interpolateCrossing(gates.finish, prev.timed, current.timed)
                    if (finish != null && finish.timestampUs > start.timestampUs) {
                        val result = SprintResult.fromDistance(
                            distanceM,
                            start.timestampUs,
                            finish.timestampUs,
                        )
                        if (result.speedMps >= minSpeedMps) {
                            return AttemptCandidate(
                                trackId,
                                start,
                                finish,
                                confidences.min(),
                                result,
                            )
                        }
                        return null
                    }
                }
            }
            previous = current
        }
        return null
    }
}
