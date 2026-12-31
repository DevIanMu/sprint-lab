package com.sprint.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.ui.InfoPageShell
import com.sprint.ui.SprintDestination
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatFriendlyDateTime
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintType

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
        Text("修改或删除模板，不影响已保存的历史成绩", color = SprintColors.InkMuted, style = SprintType.Caption)
        SprintPrimaryButton(text = "新建场地模板", onClick = onNewSite, modifier = Modifier.fillMaxWidth().testTag("sitesNewButton"))

        val ordered = templates.sortedWith(compareByDescending<SiteTemplate> { it.lastUsedAtEpochMs }.thenByDescending { it.updatedAtEpochMs })
        if (ordered.isEmpty()) {
            Text("暂无保存的场地模板，可新建并完成首次标定。", color = SprintColors.InkMuted, style = SprintType.Body)
        }
        ordered.forEach { template ->
            var menuExpanded by remember(template.id) { mutableStateOf(false) }
            var detailsExpanded by remember(template.id) { mutableStateOf(false) }
            SprintCardSurface(modifier = Modifier.testTag("siteRow_${template.id}")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        siteCardTitle(template),
                        color = SprintColors.Ink,
                        style = SprintType.HeadingSm,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SprintSecondaryButton(
                        text = if (detailsExpanded) "收起" else "详情",
                        onClick = { detailsExpanded = !detailsExpanded },
                        tag = "siteDetailsToggle_${template.id}",
                    )
                }
                if (detailsExpanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("siteDetails_${template.id}"),
                    ) {
                        Text(
                            siteDetailLines(template)[0],
                            color = SprintColors.Ink,
                            style = SprintType.DataNumber,
                        )
                        Text(
                            siteDetailLines(template)[1],
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (template.id == selectedSiteId) SprintBadge("默认场地", SprintColors.TagSage, SprintColors.TagSageInk)
                        }
                        Text(
                            if (template.lastUsedAtEpochMs > 0L) {
                                "最近使用：${formatFriendlyDateTime(template.lastUsedAtEpochMs)}"
                            } else {
                                "最近使用：尚未使用（已保存模板）"
                            },
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("siteLastUsed_${template.id}"),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SprintSecondaryButton(text = "使用", onClick = { onReuseSite(template) }, modifier = Modifier.weight(1f).testTag("siteReuse_${template.id}"))
                    Box {
                        SprintSecondaryButton(
                            text = "⋯",
                            onClick = { menuExpanded = true },
                            modifier = Modifier.semantics { contentDescription = "${template.name}更多操作" },
                            tag = "siteMore_${template.id}",
                        )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("编辑标定") },
                                onClick = {
                                    menuExpanded = false
                                    onEditSite(template)
                                },
                                modifier = Modifier.testTag("siteEdit_${template.id}"),
                            )
                            DropdownMenuItem(
                                text = { Text("复制模板") },
                                onClick = {
                                    menuExpanded = false
                                    onCopySite(template)
                                },
                                modifier = Modifier.testTag("siteCopy_${template.id}"),
                            )
                            DropdownMenuItem(
                                text = { Text("删除模板") },
                                onClick = {
                                    menuExpanded = false
                                    pendingDelete = template
                                },
                                modifier = Modifier.testTag("siteDelete_${template.id}"),
                            )
                        }
                    }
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
