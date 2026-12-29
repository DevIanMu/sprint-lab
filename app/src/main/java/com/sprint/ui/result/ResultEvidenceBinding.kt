package com.sprint.ui.result

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class EvidenceParams(val videoPath: String?, val startUs: Long, val finishUs: Long)

class ResultEvidenceBinding(initialParams: EvidenceParams) {
    var requestedParams: EvidenceParams by mutableStateOf(initialParams)
        private set
    var displayedParams: EvidenceParams? by mutableStateOf(null)
        private set
    var isLoading: Boolean by mutableStateOf(false)
        private set

    val matchesCurrent: Boolean get() = displayedParams != null && displayedParams == requestedParams

    fun beginRequest(params: EvidenceParams) {
        requestedParams = params
        displayedParams = null
        isLoading = true
    }

    fun completeRequest(params: EvidenceParams, success: Boolean): Boolean {
        if (params != requestedParams) return false
        isLoading = false
        displayedParams = if (success) params else null
        return true
    }
}


suspend fun <B> deliverResultEvidenceMap(
    recycleValue: (B) -> Unit,
    decode: () -> Map<Long, B>?,
): Map<Long, B>? {
    return com.sprint.ui.components.deliverResourceWithCleanup<Map<Long, B>>(
        releaseOnFailure = { map -> map.values.forEach { value -> runCatching { recycleValue(value) } } },
    ) { onAcquired ->
        val map = decode()
        if (map != null) onAcquired(map)
        map
    }
}
