package com.sprint.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sprint.data.OrphanCapture
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.StorageUsage
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StorageManagementScreen(
    usage: StorageUsage?,
    records: List<RecordEntity>,
    loading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onBatchDeleteConfirmed: (Set<String>) -> Unit,
    onDeleteDraftConfirmed: (String) -> Unit,
    modifier: Modifier = Modifier,
    noticeMessage: String? = null,
    onOpenDraft: ((RecordEntity) -> Unit)? = null,
    orphanCaptures: List<OrphanCapture> = emptyList(),
    onAdoptOrphan: ((String) -> Unit)? = null,
    onDeleteOrphan: ((String) -> Unit)? = null,
) {
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var confirmBatch by remember { mutableStateOf(false) }
    var pendingDraftId by remember { mutableStateOf<String?>(null) }
    var pendingOrphanFileName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(records) {
        val eligible = records.filter { it.status == RecordStatus.CONFIRMED && !it.videoDeleted }.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(eligible)
    }

    Column(
        modifier = modifier.fillMaxSize().background(SprintColors.Canvas).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier.size(44.dp).clip(SprintShapes.Sm).selectable(selected = false, onClick = onBack, role = Role.Button).testTag("storageBack"),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
            }
            Text("存储占用与视频清理", color = SprintColors.Ink, style = SprintType.HeadingMd)
        }

        SprintCardSurface {
            Text("本地视频占用", color = SprintColors.Ink, style = SprintType.HeadingSm)
            if (usage != null) {
                Text("受管目录视频总计：${formatBytes(usage.managedVideoBytes)}（${usage.managedVideoCount} 个文件）", color = SprintColors.Ink, style = SprintType.DataNumber, modifier = Modifier.testTag("storageManagedBytes"))
                Text("正式记录引用：${formatBytes(usage.formalReferencedBytes)} · 可勾选清理的正式记录：${usage.formalDeletableCount} 条", color = SprintColors.Ink, style = SprintType.Caption)
                Text("草稿与未完成受管视频：${formatBytes(usage.unconfirmedReferencedBytes)} · 未关联文件：${formatBytes(usage.unreferencedBytes)}", color = SprintColors.TagSageInk, style = SprintType.Caption, modifier = Modifier.testTag("storageProtectedBytes"))
                Text("设备可用空间：约 ${formatBytes(usage.availableBytes)}", color = SprintColors.InkMuted, style = SprintType.Caption, modifier = Modifier.testTag("storageAvailableBytes"))
            } else if (loading) {
                Text("正在统计存储占用…", color = SprintColors.InkMuted, style = SprintType.Body)
            }
            if (errorMessage != null) {
                Text(errorMessage, color = SprintColors.AccentOrange, style = SprintType.Body, modifier = Modifier.testTag("storageError"))
            }
            if (noticeMessage != null) {
                Text(noticeMessage, color = SprintColors.Ink, style = SprintType.Caption, modifier = Modifier.testTag("storageNotice"))
            }
            SprintSecondaryButton(text = "刷新占用与列表", onClick = onRefresh, tag = "storageRefreshButton", modifier = Modifier.fillMaxWidth())
        }

        Text("批量清理正式视频（默认全不选）", color = SprintColors.Ink, style = SprintType.HeadingSm)
        Text("勾选范围之外的视频绝不删除；只删受管目录内的原视频文件，并保留成绩与 videoDeleted 标记。", color = SprintColors.InkMuted, style = SprintType.Caption)
        val deletable = records.filter { it.status == RecordStatus.CONFIRMED && !it.videoDeleted }
        if (deletable.isEmpty()) {
            Text("当前没有可批量清理的正式视频。", color = SprintColors.InkMuted, style = SprintType.Body)
        }
        deletable.forEach { record ->
            val selected = record.id in selectedIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .background(if (selected) SprintColors.TintMint else SprintColors.Surface, SprintShapes.Md)
                    .selectable(
                        selected = selected,
                        onClick = { selectedIds = if (selected) selectedIds - record.id else selectedIds + record.id },
                        role = Role.Checkbox,
                    )
                    .testTag("storageSelect_${record.id}")
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Checkbox(checked = selected, onCheckedChange = null)
                Column(modifier = Modifier.weight(1f)) {
                    Text("${formatDate(record.createdAtEpochMs)} · ${record.speedMps?.let { String.format(Locale.US, "%.2f m/s", it) } ?: "—"}", color = SprintColors.Ink, style = SprintType.BodyMedium)
                    Text(record.videoUri, color = SprintColors.InkMuted, style = SprintType.Caption, maxLines = 1)
                }
            }
        }
        SprintPrimaryButton(
            text = if (selectedIds.isEmpty()) "请选择要清理的正式视频" else "批量清理选中的 ${selectedIds.size} 个正式视频",
            enabled = selectedIds.isNotEmpty(),
            onClick = { confirmBatch = true },
            modifier = Modifier.fillMaxWidth().testTag("storageBatchDeleteButton"),
        )

        Text("未完成草稿（唯一视频副本保护）", color = SprintColors.Ink, style = SprintType.HeadingSm)
        val drafts = records.filter { it.status != RecordStatus.CONFIRMED }
        if (drafts.isEmpty()) {
            Text("当前没有未完成草稿。", color = SprintColors.InkMuted, style = SprintType.Caption)
        }
        drafts.forEach { draft ->
            SprintCardSurface {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SprintBadge("草稿保护", SprintColors.TagSage, SprintColors.TagSageInk)
                    Text("${formatDate(draft.createdAtEpochMs)} · ${draft.status}", color = SprintColors.Ink, style = SprintType.Caption)
                }
                if (onOpenDraft != null) {
                    SprintSecondaryButton(
                        text = "继续分析/复核",
                        onClick = { onOpenDraft(draft) },
                        modifier = Modifier.fillMaxWidth().testTag("storageOpenDraft_${draft.id}"),
                    )
                    Text("不进入 PB；需重新完成分析与确认。", color = SprintColors.InkMuted, style = SprintType.Caption)
                }
                Text("草稿不进入 PB/趋势，也不参与上面的批量清理。只有单独确认删除草稿时才会清理其受管视频。", color = SprintColors.InkMuted, style = SprintType.Caption)
                SprintSecondaryButton(text = "删除此草稿", onClick = { pendingDraftId = draft.id }, modifier = Modifier.fillMaxWidth().testTag("storageDeleteDraft_${draft.id}"))
            }
        }

        Text("中断残留录像（files/captures）", color = SprintColors.Ink, style = SprintType.HeadingSm)
        Text("仅列出停止写入超过 15 秒的临时录像。没有可用配置侧车的文件可保留或经确认删除，不会套用默认门线。", color = SprintColors.InkMuted, style = SprintType.Caption)
        if (orphanCaptures.isEmpty()) {
            Text("当前没有可处理的中断残留录像。", color = SprintColors.InkMuted, style = SprintType.Caption)
        }
        orphanCaptures.forEach { orphan ->
            SprintCardSurface {
                Text(orphan.file.name, color = SprintColors.Ink, style = SprintType.BodyMedium)
                Text(
                    "${formatBytes(orphan.sizeBytes)} · ${if (orphan.hasSidecar) "已找到冻结配置侧车" else "无可用配置侧车"}",
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                )
                if (orphan.hasSidecar && onAdoptOrphan != null) {
                    SprintSecondaryButton(
                        text = "恢复为草稿并分析",
                        onClick = { onAdoptOrphan(orphan.file.name) },
                        modifier = Modifier.fillMaxWidth().testTag("storageAdoptOrphan_${orphan.file.name}"),
                    )
                    Text("恢复后门线仍未验证，不进入 PB；需重新完成分析与确认。", color = SprintColors.InkMuted, style = SprintType.Caption)
                }
                if (onDeleteOrphan != null) {
                    SprintSecondaryButton(
                        text = "删除残留录像",
                        onClick = { pendingOrphanFileName = orphan.file.name },
                        modifier = Modifier.fillMaxWidth().testTag("storageDeleteOrphan_${orphan.file.name}"),
                    )
                }
            }
        }
    }

    if (confirmBatch) {
        AlertDialog(
            onDismissRequest = { confirmBatch = false },
            title = { Text("确认批量删除选中的正式视频？", style = SprintType.HeadingSm) },
            text = { Text("本次仅处理已明确勾选的 ${selectedIds.size} 条正式记录，只删除受管视频目录内的对应视频。删除后失去视频复核证据，但保留成绩与 videoDeleted 标记。未选中记录、所有草稿及目录外文件均不触碰。", style = SprintType.Body) },
            confirmButton = {
                SprintPrimaryButton(
                    text = "确认删除选中视频",
                    onClick = {
                        confirmBatch = false
                        val targetIds = selectedIds
                        selectedIds = emptySet()
                        onBatchDeleteConfirmed(targetIds)
                    },
                    modifier = Modifier.testTag("storageConfirmBatchDeleteButton"),
                )
            },
            dismissButton = { SprintSecondaryButton(text = "取消", onClick = { confirmBatch = false }, tag = "storageCancelBatchDeleteButton") },
        )
    }

    pendingDraftId?.let { draftId ->
        AlertDialog(
            onDismissRequest = { pendingDraftId = null },
            title = { Text("确认删除该未完成草稿？", style = SprintType.HeadingSm) },
            text = { Text("将删除草稿记录 $draftId 及其在受管目录内的视频文件；正式成绩不受影响。目录外文件不会被删除。", style = SprintType.Body) },
            confirmButton = {
                SprintPrimaryButton(
                    text = "确认删除草稿",
                    onClick = {
                        pendingDraftId = null
                        onDeleteDraftConfirmed(draftId)
                    },
                    modifier = Modifier.testTag("storageConfirmDeleteDraftButton"),
                )
            },
            dismissButton = { SprintSecondaryButton(text = "保留草稿", onClick = { pendingDraftId = null }, tag = "storageCancelDeleteDraftButton") },
        )
    }

    pendingOrphanFileName?.let { fileName ->
        AlertDialog(
            onDismissRequest = { pendingOrphanFileName = null },
            title = { Text("确认删除这一个残留录像？", style = SprintType.HeadingSm) },
            text = {
                Text(
                    "将删除 files/captures/ 下的 $fileName 与同名配置侧车。该操作不影响正式记录、其他草稿或其他文件。",
                    style = SprintType.Body,
                )
            },
            confirmButton = {
                SprintPrimaryButton(
                    text = "确认删除残留录像",
                    onClick = {
                        pendingOrphanFileName = null
                        onDeleteOrphan?.invoke(fileName)
                    },
                    modifier = Modifier.testTag("storageConfirmDeleteOrphanButton"),
                )
            },
            dismissButton = {
                SprintSecondaryButton(
                    text = "保留残留录像",
                    onClick = { pendingOrphanFileName = null },
                    tag = "storageCancelDeleteOrphanButton",
                )
            },
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
}

private fun formatDate(epochMs: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
