package com.sprint.ui.setup

data class ImportConfirmReadiness(
    val ready: Boolean,
    val anchorMethod: String,
    val anchorTimestampsUs: List<Long>,
    val blockedReason: String?,
)

fun evaluateImportConfirmReadiness(
    isFootAnchorMode: Boolean,
    startAnchor: GroundAnchor?,
    finishAnchor: GroundAnchor?,
    manualGateEdit: Boolean,
    footDetectBusy: Boolean,
    confirmClosingEngine: Boolean,
    frameLoaded: Boolean,
    frameAligned: Boolean,
    gateValidationIsValid: Boolean,
    gateValidationWarnings: List<String>,
): ImportConfirmReadiness {
    fun blocked(reason: String) = ImportConfirmReadiness(
        ready = false,
        anchorMethod = "ManualFirstFrame",
        anchorTimestampsUs = emptyList(),
        blockedReason = reason,
    )

    when {
        confirmClosingEngine -> return blocked("正在保存门线配置，请稍候")
        footDetectBusy -> return blocked("正在识别本帧脚部，请稍候再点确认")
        !frameLoaded -> return blocked("参考帧尚未解码完成，请稍候")
        !frameAligned -> return blocked("参考帧正在对齐解码，画面帧号与目标对齐后再点确认")
        !gateValidationIsValid -> return blocked(gateValidationWarnings.firstOrNull() ?: "门线几何校验未通过")
    }

    return when {
        isFootAnchorMode && startAnchor != null && finishAnchor != null && !manualGateEdit -> ImportConfirmReadiness(
            ready = true,
            anchorMethod = "FootCrossingPositions",
            anchorTimestampsUs = listOf(startAnchor.frameTimestampUs, finishAnchor.frameTimestampUs),
            blockedReason = null,
        )
        isFootAnchorMode && manualGateEdit -> ImportConfirmReadiness(
            ready = true,
            anchorMethod = "ManualGateAdjustment",
            anchorTimestampsUs = emptyList(),
            blockedReason = null,
        )
        isFootAnchorMode -> blocked("尚未确定门线：可直接拖动画面绿/红门线后点确认，或点底部「①起点/②终点」在画面点脚生成平行门线")
        else -> ImportConfirmReadiness(
            ready = true,
            anchorMethod = "ManualFirstFrame",
            anchorTimestampsUs = emptyList(),
            blockedReason = null,
        )
    }
}
