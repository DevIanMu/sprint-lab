package com.sprint.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.sprint.analysis.CodecVideoFrameDecoder
import com.sprint.analysis.probeImportedVideo
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.ui.analysis.validateGateCalibrationForSave
import com.sprint.ui.setup.SiteSetupUiState
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun buildConfirmedImportedSnapshot(
    previousSnapshot: DraftConfigSnapshot,
    state: SiteSetupUiState,
    nowEpochMs: Long = System.currentTimeMillis(),
): DraftConfigSnapshot? {
    if (!state.runUpMeters.isFinite() || !state.distanceMeters.isFinite()) return null
    val runUpCm = (state.runUpMeters * 100.0).roundToInt()
    val distanceMm = (state.distanceMeters * 1000.0).roundToInt()
    if (runUpCm < 0 || distanceMm <= 0) return null
    if (!state.decelMeters.isFinite() || state.decelMeters < 0.0) return null
    if (!validateGateCalibrationForSave(frameLoaded = true, gates = state.gates, direction = state.direction).allowed) {
        return null
    }
    return previousSnapshot.copy(
        fps = previousSnapshot.actualFps?.roundToInt() ?: previousSnapshot.nominalFps?.roundToInt() ?: previousSnapshot.fps,
        target = state.target,
        runUpMeters = runUpCm / 100.0,
        distanceMeters = distanceMm / 1000.0,
        decelMeters = state.decelMeters,
        direction = state.direction,
        gates = state.gates,
        runUpCm = runUpCm,
        distanceMm = distanceMm,
        gatesVerified = true,
        updatedAtEpochMs = maxOf(nowEpochMs, previousSnapshot.updatedAtEpochMs + 1L),
        actualFps = previousSnapshot.actualFps,
    )
}

internal fun buildInitialImportedSnapshot(
    selectedTemplate: SiteTemplate?,
    displayName: String,
    measuredFps: Double?,
    nominalFps: Double?,
    durationUs: Long?,
    videoWidth: Int,
    videoHeight: Int,
    resolvedTime: ResolvedVideoCreatedTime,
    nowMs: Long,
): DraftConfigSnapshot {
    val runUpMeters = selectedTemplate?.runUpMeters ?: 30.0
    return DraftConfigSnapshot(
        siteId = selectedTemplate?.id ?: "imported_video",
        prepSeconds = selectedTemplate?.prepSeconds ?: 60,
        windowSeconds = selectedTemplate?.windowSeconds ?: 60,
        fps = (measuredFps ?: nominalFps)?.roundToInt(),
        reason = "ImportedVideo",
        target = selectedTemplate?.target ?: TestTarget.MaxSpeed,
        runUpMeters = runUpMeters,
        distanceMeters = 5.0,
        direction = selectedTemplate?.direction ?: RunningDirection.LeftToRight,
        gates = selectedTemplate?.gates ?: defaultGatePair(),
        runUpCm = (runUpMeters * 100.0).roundToInt(),
        distanceMm = 5000,
        gatesVerified = false,
        updatedAtEpochMs = nowMs,
        decelMeters = selectedTemplate?.decelMeters ?: 20.0,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        actualFps = measuredFps,
        videoCreatedAtEpochMs = resolvedTime.epochMs,
        videoCreatedAtSource = resolvedTime.source,
        sourceVideoName = displayName,
        videoDurationUs = durationUs,
        nominalFps = nominalFps,
        qualityWarnings = if (resolvedTime.isFallback) {
            listOf("未能确认视频创建时间，暂按导入时间记录，请核对成绩日期")
        } else {
            emptyList()
        },
    )
}

data class ImportedVideoDraft(
    val draftId: String,
    val videoPath: String,
    val siteId: String?,
    val videoCreatedAtEpochMs: Long,
    val snapshot: DraftConfigSnapshot,
)

class ImportedVideoImporter(
    private val context: Context,
    private val sprintRepo: SprintRepository,
    private val videoStore: VideoStore,
    private val configStore: DraftMeasurementConfigStore,
) {
    suspend fun importFromUri(
        uri: Uri,
        selectedTemplate: SiteTemplate?,
    ): Result<ImportedVideoDraft> = withContext(Dispatchers.IO) {
        val draftId = UUID.randomUUID().toString()
        var stagingDir: File? = null
        var staging: File? = null
        var managed: File? = null
        var draftRowBound = false
        var sidecarWritten = false
        try {
            val metadata = readSafMetadata(uri, draftId)
            val usable = videoStore.usableSpaceBytes()
            if (metadata.sizeBytes != null && metadata.sizeBytes > 0L &&
                (metadata.sizeBytes > Long.MAX_VALUE - IMPORT_SPACE_MARGIN_BYTES ||
                    metadata.sizeBytes + IMPORT_SPACE_MARGIN_BYTES > usable)
            ) {
                return@withContext Result.failure(ImportedVideoFailure("存储空间不足，未导入视频（相册原文件未改动）"))
            }

            val directory = File(context.filesDir, "import_staging")
            if (!directory.mkdirs() && !directory.isDirectory) {
                throw ImportedVideoFailure("无法创建导入暂存目录，相册原视频未改动")
            }
            stagingDir = directory
            val stagingFile = File(directory, "import_$draftId.mp4")
            staging = stagingFile
            if (stagingFile.exists() && !stagingFile.delete()) {
                throw ImportedVideoFailure("无法清理导入暂存文件，相册原视频未改动")
            }
            copySafVideo(uri, stagingFile, usable)

            val managedFile = videoStore.finalizeVideo(draftId, stagingFile)
            managed = managedFile
            val firstFrameDimensions = try {
                CodecVideoFrameDecoder(managedFile).use { decoder ->
                    val frame = decoder.next() ?: throw ImportedVideoFailure("视频没有可解码画面")
                    frame.use { it.bitmap.width to it.bitmap.height }
                }
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                throw ImportedVideoFailure("无法解码该视频画面，未导入（相册原视频未改动）", failure)
            }

            val probe = probeImportedVideo(managedFile)
            val nowMs = System.currentTimeMillis()
            val mvhdEpochMs = readMp4CreationTimeEpochMs(managedFile, nowMs)
            val resolvedTime = resolveVideoCreatedTime(
                mvhdEpochMs = mvhdEpochMs,
                fileName = metadata.displayName,
                safLastModifiedRaw = metadata.safLastModifiedRaw,
                nowMs = nowMs,
            )
            val snapshot = buildInitialImportedSnapshot(
                selectedTemplate = selectedTemplate,
                displayName = metadata.displayName,
                measuredFps = probe.measuredFps,
                nominalFps = probe.nominalFps,
                durationUs = probe.durationUs,
                videoWidth = firstFrameDimensions.first,
                videoHeight = firstFrameDimensions.second,
                resolvedTime = resolvedTime,
                nowMs = nowMs,
            )
            val json = DraftConfigSnapshotCodec.encode(snapshot)
            if (!configStore.write(draftId, json)) {
                throw ImportedVideoFailure("写入草稿配置侧车失败，未导入视频（相册原视频未改动）")
            }
            sidecarWritten = true
            val protocol = ProtocolKey(
                target = requireNotNull(snapshot.target),
                runUpCm = requireNotNull(snapshot.runUpCm),
                distanceMm = requireNotNull(snapshot.distanceMm),
            )
            sprintRepo.createDraft(
                protocol = protocol,
                videoUri = managedFile.absolutePath,
                configSnapshotJson = json,
                id = draftId,
                createdAtEpochMs = resolvedTime.epochMs,
            )
            draftRowBound = true
            sprintRepo.markIncomplete(draftId)
            Result.success(
                ImportedVideoDraft(
                    draftId = draftId,
                    videoPath = managedFile.absolutePath,
                    siteId = snapshot.siteId,
                    videoCreatedAtEpochMs = resolvedTime.epochMs,
                    snapshot = snapshot,
                ),
            )
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            if (failure is ImportedVideoFailure) {
                Result.failure(failure)
            } else {
                Result.failure(
                    ImportedVideoFailure(
                        "导入视频失败，未导入（相册原视频未改动）：${failure.message ?: failure.javaClass.simpleName}",
                        failure,
                    ),
                )
            }
        } finally {
            if (!draftRowBound) {
                runCatching { videoStore.deleteOwnedFile(managed?.absolutePath) }
                runCatching { staging?.delete() }
                if (sidecarWritten) runCatching { configStore.delete(draftId) }
            }
            runCatching { stagingDir?.delete() }
        }
    }

    private fun readSafMetadata(uri: Uri, draftId: String): SafVideoMetadata {
        val basicProjection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val fullProjection = basicProjection + DocumentsContract.Document.COLUMN_LAST_MODIFIED
        return runCatching { querySafMetadata(uri, fullProjection, draftId) }.getOrNull()
            ?: runCatching { querySafMetadata(uri, basicProjection, draftId) }.getOrNull()
            ?: SafVideoMetadata("imported_$draftId.mp4", null, null)
    }

    private fun querySafMetadata(
        uri: Uri,
        projection: Array<String>,
        draftId: String,
    ): SafVideoMetadata? {
        val cursor = context.contentResolver.query(uri, projection, null, null, null) ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
            val lastModifiedIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val displayName = if (nameIndex >= 0 && !it.isNull(nameIndex)) it.getString(nameIndex) else null
            val sizeBytes = if (sizeIndex >= 0 && !it.isNull(sizeIndex)) it.getLong(sizeIndex) else null
            val lastModified = if (lastModifiedIndex >= 0 && !it.isNull(lastModifiedIndex)) {
                it.getLong(lastModifiedIndex)
            } else {
                null
            }
            return SafVideoMetadata(
                displayName = displayName?.takeIf { it.isNotBlank() } ?: "imported_$draftId.mp4",
                sizeBytes = sizeBytes,
                safLastModifiedRaw = lastModified,
            )
        }
    }

    private fun copySafVideo(uri: Uri, staging: File, usableSpaceBytes: Long) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw ImportedVideoFailure("无法读取所选视频，相册原文件未改动")
        input.use { source ->
            FileOutputStream(staging).use { output ->
                val buffer = ByteArray(64 * 1024)
                var copied = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    output.write(buffer, 0, count)
                    copied += count
                    if (staging.length() > usableSpaceBytes) {
                        throw ImportedVideoFailure("存储空间不足，未导入视频（相册原文件未改动）")
                    }
                }
                if (copied <= 0L) throw ImportedVideoFailure("所选视频为空，未导入（相册原视频未改动）")
            }
        }
    }
}

private data class SafVideoMetadata(
    val displayName: String,
    val sizeBytes: Long?,
    val safLastModifiedRaw: Long?,
)

private class ImportedVideoFailure(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

private const val IMPORT_SPACE_MARGIN_BYTES = 64L * 1024 * 1024
