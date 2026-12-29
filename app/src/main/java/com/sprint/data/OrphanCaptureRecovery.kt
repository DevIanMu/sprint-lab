package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TimingConfig
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.file.Files
import kotlin.math.roundToInt

private const val ORPHAN_COOLDOWN_MS = 15_000L
private val CAPTURE_VIDEO_NAME = Regex("capture_[A-Za-z0-9-]+\\.mp4")
private val CAPTURE_SIDECAR_NAME = Regex("capture_[A-Za-z0-9-]+\\.json")

data class OrphanCapture(
    val file: File,
    val hasSidecar: Boolean,
    val sidecarSnapshotJson: String?,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)

data class AdoptedOrphanCapture(
    val draftId: String,
    val videoPath: String,
    val siteId: String,
)

fun pendingCaptureSnapshotJson(
    site: SiteTemplate,
    timing: TimingConfig,
    fps: Int,
    videoWidth: Int,
    videoHeight: Int,
    cameraId: String,
    nowEpochMs: Long = System.currentTimeMillis(),
): String = DraftConfigSnapshotCodec.encode(
    DraftConfigSnapshot(
        siteId = site.id,
        prepSeconds = timing.prepSeconds,
        windowSeconds = timing.windowSeconds,
        fps = fps,
        reason = "PendingCapture",
        target = site.target,
        runUpMeters = site.runUpMeters,
        distanceMeters = site.distanceMeters,
        direction = site.direction,
        gates = site.gates,
        runUpCm = site.protocolKey.runUpCm,
        distanceMm = site.protocolKey.distanceMm,
        gatesVerified = false,
        updatedAtEpochMs = nowEpochMs,
        siteName = site.name,
        decelMeters = site.decelMeters,
        lensLabel = site.lensLabel,
        cameraId = cameraId,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        actualFps = fps.toDouble(),
    ),
)

fun recoveredOrphanSnapshotJson(json: String?, nowEpochMs: Long): String? {
    val snapshot = DraftConfigSnapshotCodec.decode(json) ?: return null
    if (snapshot.siteId.isBlank() || snapshot.target == null || snapshot.gates == null) return null
    if (snapshot.prepSeconds <= 0 || snapshot.windowSeconds <= 0) return null
    val runUpCm = snapshot.runUpCm
        ?: snapshot.runUpMeters?.let { (it * 100.0).roundToInt() }
        ?: return null
    val distanceMm = snapshot.distanceMm
        ?: snapshot.distanceMeters?.let { (it * 1000.0).roundToInt() }
        ?: return null
    if (runUpCm < 0 || distanceMm <= 0) return null
    return DraftConfigSnapshotCodec.encode(
        snapshot.copy(
            reason = "OrphanRecovered",
            runUpMeters = runUpCm / 100.0,
            distanceMeters = distanceMm / 1000.0,
            runUpCm = runUpCm,
            distanceMm = distanceMm,
            gatesVerified = false,
            updatedAtEpochMs = nowEpochMs,
            selectedTrackId = null,
        ),
    )
}

class PendingCaptureSidecar(capturesDir: File) {
    private val canonicalDir = runCatching { capturesDir.canonicalFile }.getOrElse { capturesDir.absoluteFile }
    private val recovery = OrphanCaptureRecovery(canonicalDir)
    private val store = FileDraftMeasurementConfigStore(canonicalDir)

    fun write(outputFile: File, snapshotJson: String): Boolean {
        val expected = recovery.ownedCaptureFile(outputFile.name) ?: return false
        val actual = runCatching { outputFile.canonicalFile }.getOrNull() ?: return false
        if (expected != actual || snapshotJson.isBlank()) return false
        return store.write(outputFile.nameWithoutExtension, snapshotJson)
    }
}

class OrphanCaptureRecovery(
    private val capturesDir: File,
    internal val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    fun scan(): List<OrphanCapture> {
        val dir = runCatching { capturesDir.canonicalFile }.getOrNull() ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        val now = nowEpochMs()
        val files = dir.listFiles()?.toList().orEmpty()
        files.asSequence()
            .filter { it.isFile && isCooledDown(it, now) }
            .mapNotNull { ownedSidecarFile(it.name) }
            .filter { sidecar ->
                val video = File(dir, "${sidecar.nameWithoutExtension}.mp4")
                !video.exists()
            }
            .forEach { sidecar -> runCatching { sidecar.delete() } }

        return files.asSequence()
            .filter { it.isFile && it.length() > 0L && isCooledDown(it, now) }
            .mapNotNull { ownedCaptureFile(it.name) }
            .distinctBy { it.name }
            .sortedBy { it.name }
            .map { video ->
                val sidecar = ownedSidecarFile("${video.nameWithoutExtension}.json")
                val json = sidecar?.takeIf { it.isFile }?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
                val usableJson = json?.takeIf { recoveredOrphanSnapshotJson(it, now) != null }
                OrphanCapture(
                    file = video,
                    hasSidecar = usableJson != null,
                    sidecarSnapshotJson = usableJson,
                    sizeBytes = video.length(),
                    lastModifiedMs = video.lastModified(),
                )
            }
            .toList()
    }

    fun delete(fileName: String): Boolean {
        val video = ownedCaptureFile(fileName) ?: return false
        if (!video.isFile || !isCooledDown(video, nowEpochMs()) || !video.delete()) return false
        val sidecar = ownedSidecarFile("${video.nameWithoutExtension}.json")
        return sidecar?.let { !it.isFile || it.delete() } ?: true
    }

    internal fun ownedCaptureFile(fileName: String): File? = ownedDirectChild(fileName, CAPTURE_VIDEO_NAME)

    private fun ownedSidecarFile(fileName: String): File? = ownedDirectChild(fileName, CAPTURE_SIDECAR_NAME)

    private fun ownedDirectChild(fileName: String, allowedName: Regex): File? {
        if (!allowedName.matches(fileName)) return null
        val dir = runCatching { capturesDir.canonicalFile }.getOrNull() ?: return null
        val file = runCatching { File(dir, fileName).canonicalFile }.getOrNull() ?: return null
        return file.takeIf { it.parentFile == dir }
    }

    private fun isCooledDown(file: File, now: Long): Boolean = now - file.lastModified() > ORPHAN_COOLDOWN_MS
}

class OrphanCaptureAdopter(
    private val recovery: OrphanCaptureRecovery,
    private val repository: SprintRepository,
    private val videoStore: VideoStore,
    private val configStore: DraftMeasurementConfigStore,
) {
    suspend fun adopt(fileName: String, newDraftId: String): AdoptedOrphanCapture {
        val orphan = recovery.scan().firstOrNull { it.file.name == fileName && it.hasSidecar }
            ?: throw IllegalArgumentException("残留录像不存在、仍在写入，或没有可用的冻结配置快照；原文件未移动")
        val now = recovery.nowEpochMs()
        val snapshotJson = requireNotNull(recoveredOrphanSnapshotJson(orphan.sidecarSnapshotJson, now))
        val snapshot = requireNotNull(DraftConfigSnapshotCodec.decode(snapshotJson))
        val protocol = ProtocolKey(
            target = requireNotNull(snapshot.target),
            runUpCm = requireNotNull(snapshot.runUpCm),
            distanceMm = requireNotNull(snapshot.distanceMm),
        )
        val source = orphan.file
        val finalized = videoStore.finalizeVideo(newDraftId, source)

        try {
            if (!configStore.write(newDraftId, snapshotJson)) {
                throw IllegalStateException("配置快照写入失败")
            }
        } catch (failure: Throwable) {
            restoreAfterFailure(finalized, source, failure)
        }

        try {
            repository.createDraft(
                protocol = protocol,
                videoUri = finalized.absolutePath,
                configSnapshotJson = snapshotJson,
                id = newDraftId,
                createdAtEpochMs = now,
            )
        } catch (failure: Throwable) {
            restoreAfterFailure(finalized, source, failure)
        }

        try {
            repository.markIncomplete(newDraftId)
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            throw IllegalStateException(
                "视频已保留在 ${finalized.absolutePath}，草稿 $newDraftId 仍为非正式状态，但标记未完成失败：${failure.message ?: failure.javaClass.simpleName}",
                failure,
            )
        }

        val sidecar = File(source.parentFile, "${source.nameWithoutExtension}.json")
        runCatching { if (sidecar.isFile) sidecar.delete() }
        return AdoptedOrphanCapture(
            draftId = newDraftId,
            videoPath = finalized.absolutePath,
            siteId = snapshot.siteId,
        )
    }

    private fun restoreAfterFailure(finalized: File, source: File, failure: Throwable): Nothing {
        var restored = false
        if (!source.exists() && finalized.isFile) {
            restored = runCatching { finalized.renameTo(source) }.getOrDefault(false)
            if (!restored) {
                restored = runCatching {
                    Files.move(finalized.toPath(), source.toPath())
                    true
                }.getOrDefault(false)
            }
        }
        if (failure is CancellationException && restored) throw failure
        val location = if (restored) {
            "原残留录像已恢复到 ${source.absolutePath}"
        } else {
            "视频字节保留在 ${finalized.absolutePath}，请从该路径保留并恢复"
        }
        throw IllegalStateException(
            "恢复草稿失败：${failure.message ?: failure.javaClass.simpleName}。$location",
            failure,
        )
    }
}
