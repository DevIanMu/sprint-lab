package com.sprint.ui.review

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class ReviewFrameBindingState(initialFrame: Long) {
    var requestedFrame: Long by mutableStateOf(initialFrame)
        private set
    var displayedFrame: Long? by mutableStateOf(null)
        private set
    var displayedTimestampUs: Long? by mutableStateOf(null)
        private set
    var isLoading: Boolean by mutableStateOf(false)
        private set

    val isFrameReady: Boolean get() = displayedFrame != null && displayedFrame == requestedFrame
    val canBindFrameActions: Boolean get() = isFrameReady
    val shouldShowHipOverlay: Boolean get() = isFrameReady

    fun beginRequest(frameIndex: Long) {
        requestedFrame = frameIndex
        displayedFrame = null
        displayedTimestampUs = null
        isLoading = true
    }

    fun completeRequest(frameIndex: Long, timestampUs: Long?, success: Boolean): Boolean {
        if (frameIndex != requestedFrame) return false
        isLoading = false
        if (success && timestampUs != null) {
            displayedFrame = frameIndex
            displayedTimestampUs = timestampUs
        } else {
            displayedFrame = null
            displayedTimestampUs = null
        }
        return true
    }
}
