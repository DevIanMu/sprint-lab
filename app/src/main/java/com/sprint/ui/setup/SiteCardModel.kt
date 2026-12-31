package com.sprint.ui.setup

import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.ui.components.formatTimingNumber

fun siteCardTitle(template: SiteTemplate): String =
    "${template.name} · ${formatTimingNumber(template.distanceMeters)}m"

fun siteDetailLines(template: SiteTemplate): List<String> = listOf(
    "${if (template.target.name == "MaxSpeed") "最高速度分段" else "普通行进间"} · 助跑${formatTimingNumber(template.runUpMeters)}m · 分段${formatTimingNumber(template.distanceMeters)}m · 减速${formatTimingNumber(template.decelMeters)}m",
    "${template.fps}fps · 准备${template.prepSeconds}s · 窗口${template.windowSeconds}s · ${if (template.direction == RunningDirection.LeftToRight) "左→右" else "右→左"}",
)
