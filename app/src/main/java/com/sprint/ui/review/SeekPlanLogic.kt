package com.sprint.ui.review

fun findGlobalIndexForPts(ptsList: List<Long>, pts: Long): Long {
    if (ptsList.isEmpty()) return 0L
    var low = 0
    var high = ptsList.lastIndex
    while (low <= high) {
        val mid = (low + high).ushr(1)
        val value = ptsList[mid]
        when {
            value == pts -> return mid.toLong()
            value < pts -> low = mid + 1
            else -> high = mid - 1
        }
    }
    return high.coerceAtLeast(0).toLong()
}

enum class DecodeStepStrategy {
    CACHE_HIT,
    FORWARD_SEQUENTIAL,
    SEEK_KEYFRAME,
}

fun chooseDecodeStrategy(
    targetIndex: Long,
    cachedIndices: Set<Long>,
    lastDecodedGlobalIndex: Long?,
    hasOpenDecoder: Boolean,
    forwardThreshold: Int = 40,
): DecodeStepStrategy {
    require(forwardThreshold >= 0) { "forwardThreshold must be non-negative" }
    if (targetIndex in cachedIndices) return DecodeStepStrategy.CACHE_HIT
    val last = lastDecodedGlobalIndex
    if (hasOpenDecoder && last != null && targetIndex > last && targetIndex - last <= forwardThreshold) {
        return DecodeStepStrategy.FORWARD_SEQUENTIAL
    }
    return DecodeStepStrategy.SEEK_KEYFRAME
}
