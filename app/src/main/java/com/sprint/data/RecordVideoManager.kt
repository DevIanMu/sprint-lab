package com.sprint.data

import kotlinx.coroutines.CancellationException

data class StorageUsage(
    val managedVideoBytes: Long,
    val managedVideoCount: Int,
    val formalReferencedBytes: Long,
    val unconfirmedReferencedBytes: Long,
    val unreferencedBytes: Long,
    val formalDeletableCount: Int,
    val availableBytes: Long,
)

data class VideoDeleteSummary(
    val selectedCount: Int,
    val videosDeleted: Int,
    val markedRecords: Int,
    val skippedUnconfirmed: Int,
    val skippedAlreadyDeleted: Int,
    val skippedOutOfManagedDir: Int,
    val skippedSharedReference: Int,
    val failedCount: Int,
    val skippedMissing: Int = 0,
    val markedMissingFiles: Int = 0,
)

fun formatVideoDeleteSummary(summary: VideoDeleteSummary): String {
    val parts = mutableListOf<String>()
    if (summary.videosDeleted > 0) parts += "新删文件 ${summary.videosDeleted}"
    if (summary.markedRecords > 0) parts += "写入删除标记成功 ${summary.markedRecords}"
    if (summary.markedMissingFiles > 0) parts += "补记删除状态 ${summary.markedMissingFiles}"
    if (summary.skippedUnconfirmed > 0) parts += "草稿/未确认跳过 ${summary.skippedUnconfirmed}"
    if (summary.skippedAlreadyDeleted > 0) parts += "已删除跳过 ${summary.skippedAlreadyDeleted}"
    if (summary.skippedOutOfManagedDir > 0) parts += "目录外跳过 ${summary.skippedOutOfManagedDir}"
    if (summary.skippedSharedReference > 0) parts += "共享引用跳过 ${summary.skippedSharedReference}"
    if (summary.skippedMissing > 0) parts += "记录不存在跳过 ${summary.skippedMissing}"
    if (summary.failedCount > 0) parts += "失败 ${summary.failedCount}"
    return if (parts.isEmpty()) "处理 ${summary.selectedCount} 条：无文件或元数据变更" else "处理 ${summary.selectedCount} 条：" + parts.joinToString("，")
}

fun formatVideoDeleteDetailNotice(summary: VideoDeleteSummary): String = when {
    summary.markedMissingFiles > 0 && summary.videosDeleted == 0 ->
        "原视频文件此前已缺失，本次仅补记删除状态（videoDeleted）；成绩与冻结快照保留"
    summary.markedRecords > 0 && summary.videosDeleted > 0 && summary.failedCount == 0 ->
        "已删除受管原视频并写入 videoDeleted 标记；成绩与冻结快照保留"
    summary.videosDeleted > 0 ->
        "已新删 ${summary.videosDeleted} 个文件（其中 ${summary.markedRecords} 条写入标记成功），有 ${summary.failedCount} 条未写入标记；请刷新核对"
    summary.markedRecords > 0 ->
        "已补记删除状态（videoDeleted）；未报告新删原视频文件"
    summary.skippedAlreadyDeleted > 0 -> "视频已是删除状态（videoDeleted=true），未重复删除文件"
    summary.skippedSharedReference > 0 -> "原视频被其他记录共享引用，未删除文件也未写入删除标记"
    summary.skippedOutOfManagedDir > 0 -> "原视频不在受管目录内：未删除文件，也未写入删除标记"
    summary.skippedUnconfirmed > 0 -> "记录不是正式成绩，未删除其视频"
    summary.failedCount > 0 -> "视频清理未完成：文件或元数据可能部分变化，请刷新核对后再操作"
    else -> "视频未删除：记录不存在或未执行变更"
}

class RecordVideoManager(
    private val repository: SprintRepository,
    private val videoStore: VideoStore,
    private val availableBytesProvider: () -> Long = { videoStore.usableSpaceBytes() },
) {
    suspend fun usage(): StorageUsage {
        val all = repository.allRecords()
        val files = videoStore.ownedFiles()
        val sizesByPath = files.associate { file ->
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            canonical to file.length()
        }
        val protectedDraftPaths = mutableSetOf<String>()
        val formalPaths = mutableSetOf<String>()
        var formalDeletableCount = 0
        for (record in all) {
            if (record.videoDeleted || !videoStore.isManagedVideoFile(record.videoUri)) continue
            val path = canonicalPath(record.videoUri) ?: continue
            if (path !in sizesByPath) continue
            if (record.status != RecordStatus.CONFIRMED) {
                protectedDraftPaths += path
            } else {
                formalPaths += path
                formalDeletableCount++
            }
        }
        val draftOnlyPaths = protectedDraftPaths
        val formalOnlyPaths = formalPaths - draftOnlyPaths
        return StorageUsage(
            managedVideoBytes = sizesByPath.values.sum(),
            managedVideoCount = sizesByPath.size,
            formalReferencedBytes = formalOnlyPaths.sumOf { sizesByPath[it] ?: 0L },
            unconfirmedReferencedBytes = draftOnlyPaths.sumOf { sizesByPath[it] ?: 0L },
            unreferencedBytes = sizesByPath.filterKeys { it !in protectedDraftPaths && it !in formalOnlyPaths }.values.sum(),
            formalDeletableCount = formalDeletableCount,
            availableBytes = runCatching { availableBytesProvider() }.getOrDefault(0L),
        )
    }

    suspend fun deleteConfirmedVideo(recordId: String, confirmed: Boolean): VideoDeleteSummary =
        deleteConfirmedVideos(setOf(recordId), confirmed)

    suspend fun deleteConfirmedVideos(selectedIds: Set<String>, confirmed: Boolean): VideoDeleteSummary {
        if (!confirmed) {
            return VideoDeleteSummary(0, 0, 0, 0, 0, 0, 0, 0)
        }
        val all = try {
            repository.allRecords()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return VideoDeleteSummary(selectedIds.size, 0, 0, 0, 0, 0, 0, failedCount = selectedIds.size)
        }
        var videosDeleted = 0
        var markedRecords = 0
        var skippedUnconfirmed = 0
        var skippedAlreadyDeleted = 0
        var skippedOutOfManagedDir = 0
        var skippedSharedReference = 0
        var failedCount = 0
        var skippedMissing = 0
        var markedMissingFiles = 0

        for (id in selectedIds.sorted()) {
            val record = try {
                all.firstOrNull { it.id == id } ?: repository.byId(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                failedCount++
                continue
            }
            if (record == null) {
                skippedMissing++
                continue
            }
            if (record.status != RecordStatus.CONFIRMED) {
                skippedUnconfirmed++
                continue
            }
            if (record.videoDeleted) {
                skippedAlreadyDeleted++
                continue
            }
            val path = record.videoUri
            if (!videoStore.isManagedVideoFile(path)) {
                skippedOutOfManagedDir++
                continue
            }
            val referencedElsewhere = all.any { other ->
                other.id != record.id && !other.videoDeleted && sameManagedFile(other.videoUri, path)
            }
            if (referencedElsewhere) {
                skippedSharedReference++
                continue
            }

            try {
                val existed = videoStore.ownedFileExists(path)
                val removed = videoStore.deleteOwnedFile(path)
                if (removed || !existed || !videoStore.ownedFileExists(path)) {
                    if (removed) videosDeleted++
                    try {
                        if (repository.markVideoDeleted(record.id)) {
                            markedRecords++
                            if (!existed && !removed) markedMissingFiles++
                        } else {
                            failedCount++
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        failedCount++
                    }
                } else {
                    failedCount++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                failedCount++
            }
        }

        return VideoDeleteSummary(
            selectedCount = selectedIds.size,
            videosDeleted = videosDeleted,
            markedRecords = markedRecords,
            skippedUnconfirmed = skippedUnconfirmed,
            skippedAlreadyDeleted = skippedAlreadyDeleted,
            skippedOutOfManagedDir = skippedOutOfManagedDir,
            skippedSharedReference = skippedSharedReference,
            failedCount = failedCount,
            skippedMissing = skippedMissing,
            markedMissingFiles = markedMissingFiles,
        )
    }

    private fun canonicalPath(path: String): String? =
        runCatching { java.io.File(path).canonicalPath }.getOrNull()

    private fun sameManagedFile(first: String, second: String): Boolean {
        if (!videoStore.isManagedVideoFile(first) || !videoStore.isManagedVideoFile(second)) return false
        return canonicalPath(first) == canonicalPath(second)
    }
}
