package com.sprint.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.sprint.data.SiteTemplate
import com.sprint.ui.InfoPageShell
import com.sprint.ui.SprintDestination
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SiteLibraryScreen(
    templates: List<SiteTemplate>,
    selectedSiteId: String?,
    onNewSite: () -> Unit,
    onEditSite: (SiteTemplate) -> Unit,
    onReuseSite: (SiteTemplate) -> Unit,
    onCopySite: (SiteTemplate) -> Unit,
    onDeleteSite: (SiteTemplate) -> Unit,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<SiteTemplate?>(null) }

    InfoPageShell(selectedTab = "sites", onTab = onTab, modifier = modifier) {
        Text("场地模板库", color = SprintColors.Ink, style = SprintType.HeadingLg)
        Text("模板复用门线参考；后续修改或删除模板不会改变已保存历史中的冻结快照。", color = SprintColors.InkMuted, style = SprintType.Caption)
        SprintPrimaryButton(text = "新建场地模板", onClick = onNewSite, modifier = Modifier.fillMaxWidth().testTag("sitesNewButton"))

        val ordered = templates.sortedWith(compareByDescending<SiteTemplate> { it.lastUsedAtEpochMs }.thenByDescending { it.updatedAtEpochMs })
        if (ordered.isEmpty()) {
            Text("暂无保存的场地模板，可新建并完成首次标定。", color = SprintColors.InkMuted, style = SprintType.Body)
        }
        ordered.forEach { template ->
            SprintCardSurface(modifier = Modifier.testTag("siteRow_${template.id}")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(template.name, color = SprintColors.Ink, style = SprintType.HeadingSm)
                    if (template.id == selectedSiteId) SprintBadge("默认场地", SprintColors.TagSage, SprintColors.TagSageInk)
                }
                Text(
                    "${if (template.target.name == "MaxSpeed") "最高速度分段" else "普通行进间"} · 助跑 ${formatTimingNumber(template.runUpMeters)} m · 分段 ${formatTimingNumber(template.distanceMeters)} m · 减速 ${formatTimingNumber(template.decelMeters)} m",
                    color = SprintColors.Ink,
                    style = SprintType.DataNumber,
                )
                Text(
                    "${template.effectiveLensLabel} · ${template.videoWidth}×${template.videoHeight} @ ${template.fps} fps · 准备/窗口 ${template.prepSeconds}/${template.windowSeconds} s",
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                )
                Text(
                    if (template.lastUsedAtEpochMs > 0L) {
                        "最近使用：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(template.lastUsedAtEpochMs))}"
                    } else {
                        "最近使用：尚未使用（已保存模板）"
                    },
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                    modifier = Modifier.testTag("siteLastUsed_${template.id}"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SprintSecondaryButton(text = "复用确认", onClick = { onReuseSite(template) }, modifier = Modifier.weight(1f).testTag("siteReuse_${template.id}"))
                    SprintSecondaryButton(text = "编辑标定", onClick = { onEditSite(template) }, modifier = Modifier.weight(1f).testTag("siteEdit_${template.id}"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SprintSecondaryButton(text = "复制模板", onClick = { onCopySite(template) }, modifier = Modifier.weight(1f).testTag("siteCopy_${template.id}"))
                    SprintSecondaryButton(text = "删除模板", onClick = { pendingDelete = template }, modifier = Modifier.weight(1f).testTag("siteDelete_${template.id}"))
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除场地模板「${target.name}」？", style = SprintType.HeadingSm) },
            text = { Text("只删除这条场地模板及默认选中状态；历史正式成绩、时间戳、冻结配置快照和原视频全部保留。此操作不影响测量数据库记录。", style = SprintType.Body) },
            confirmButton = {
                SprintSecondaryButton(
                    text = "确认删除模板",
                    onClick = {
                        pendingDelete = null
                        onDeleteSite(target)
                    },
                    modifier = Modifier.testTag("siteConfirmDeleteButton"),
                )
            },
            dismissButton = { SprintSecondaryButton(text = "取消", onClick = { pendingDelete = null }, tag = "siteCancelDeleteButton") },
        )
    }
}
