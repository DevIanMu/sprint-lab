package com.sprint.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sprint.camera.Camera2Probe
import com.sprint.camera.CameraCapability
import com.sprint.camera.VideoSize
import com.sprint.camera.assessStorage
import com.sprint.camera.resolveCaptureConfig
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.TimingConfig
import com.sprint.analysis.readVideoTimelineIndex
import com.sprint.data.CaptureDraftStore
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.DraftMeasurementConfigStore
import com.sprint.data.ExistingVideoCandidate
import com.sprint.data.FileDraftMeasurementConfigStore
import com.sprint.data.ImportedVideoImporter
import com.sprint.data.StagedVideoImport
import com.sprint.data.VideoDuplicateMatcher
import com.sprint.data.VideoSha256Cache
import com.sprint.data.OrphanCapture
import com.sprint.data.OrphanCaptureAdopter
import com.sprint.data.OrphanCaptureRecovery
import com.sprint.data.PendingCaptureSidecar
import com.sprint.data.ResolvedDraftMeasurement
import com.sprint.data.pendingCaptureSnapshotJson
import com.sprint.data.resolveDraftMeasurement
import com.sprint.data.resolvedMeasurementFromSnapshotJson
import com.sprint.data.RecordEntity
import com.sprint.data.SettingsRepository
import com.sprint.data.StorageUsage
import com.sprint.data.RecordStatus
import com.sprint.data.RecordVideoManager
import com.sprint.data.buildConfirmedImportedSnapshot
import com.sprint.data.formatVideoDeleteDetailNotice
import com.sprint.data.formatVideoDeleteSummary
import com.sprint.data.SiteTemplate
import com.sprint.data.SiteTemplateCodec
import com.sprint.data.SprintRepository
import com.sprint.ui.capture.CameraPermissionState
import com.sprint.ui.capture.CaptureCompletion
import com.sprint.ui.capture.CaptureScreen
import com.sprint.ui.capture.CaptureViewModel
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintMeasureText
import com.sprint.ui.components.SprintNumberField
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatFriendlyDateTime
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.analysis.AnalysisDestination
import com.sprint.ui.analysis.DraftAnalysisSessionCache
import com.sprint.ui.analysis.SelectionDestination
import com.sprint.ui.analysis.validateGateCalibrationForSave
import com.sprint.ui.result.ResultDestination
import com.sprint.ui.result.ResultSaveController
import com.sprint.ui.history.HistoryDetailMapper
import com.sprint.ui.history.HistoryDetailScreen
import com.sprint.ui.history.HistoryFilter
import com.sprint.ui.history.HistoryListResult
import com.sprint.ui.history.HistoryQueryService
import com.sprint.ui.history.HistoryScreen
import com.sprint.ui.history.HistoryTrendResult
import com.sprint.ui.history.TrendMetric
import com.sprint.ui.history.formatLatestHomeSummary
import com.sprint.ui.history.resolveEffectivePeriodDays
import com.sprint.ui.review.ReviewDestination
import com.sprint.ui.review.ReviewPolicy
import com.sprint.ui.review.ReviewViewModel
import com.sprint.ui.review.nearestFrameToTimestamp
import com.sprint.ui.review.reReviewDestinationForRecord
import com.sprint.ui.settings.CameraDiagnosticsScreen
import com.sprint.ui.settings.StorageManagementScreen
import com.sprint.ui.setup.ImportFootAnchorWorkspace
import com.sprint.ui.setup.SiteLibraryScreen
import com.sprint.ui.setup.SiteSetupScreen
import com.sprint.ui.setup.SiteSetupViewModel
import com.sprint.ui.setup.TemplateConfirmScreen
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.UUID

sealed interface SprintDestination {
    val entryId: String

    data class Home(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Sites(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class History(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class HistoryDetail(val recordId: String, override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Storage(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Settings(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Diagnostics(override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Setup(val siteId: String? = null, override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class ImportSetup(
        val draftId: String,
        val videoPath: String,
        val siteId: String? = null,
        override val entryId: String = UUID.randomUUID().toString(),
    ) : SprintDestination
    data class Confirm(val site: SiteTemplate, override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Capture(val site: SiteTemplate, override val entryId: String = UUID.randomUUID().toString()) : SprintDestination
    data class Analysis(
        val draftId: String?,
        val videoPath: String?,
        val recoveryDraftId: String? = null,
        val errorMessage: String? = null,
        override val entryId: String = UUID.randomUUID().toString(),
        val siteId: String? = null,
    ) : SprintDestination

    data class Result(
        val draftId: String?,
        val videoPath: String?,
        val startUs: Long?,
        val finishUs: Long?,
        val reviewed: Boolean,
        val lowConfidence: Boolean,
        val candidateCount: Int,
        val suggestedStartUs: Long? = startUs,
        val suggestedFinishUs: Long? = finishUs,
        val trackId: Long? = null,
        val siteId: String? = null,
        override val entryId: String = UUID.randomUUID().toString(),
        val frozenConfigJson: String? = null,
    ) : SprintDestination

    data class Review(
        val draftId: String?,
        val videoPath: String?,
        val startUs: Long?,
        val finishUs: Long?,
        val currentFrame: Long = 0L,
        val currentFrameUs: Long = 0L,
        val suggestedStartUs: Long? = startUs,
        val suggestedFinishUs: Long? = finishUs,
        val lowConfidence: Boolean = true,
        val candidateCount: Int = 1,
        val trackId: Long? = null,
        override val entryId: String = UUID.randomUUID().toString(),
        val frozenConfigJson: String? = null,
        val reReviewRecordId: String? = null,
        val reReviewStagedVideoPath: String? = null,
    ) : SprintDestination
}


internal class DraftConfigLoad(
    val draft: RecordEntity?,
    val resolved: ResolvedDraftMeasurement?,
    val videoPath: String?,
    val dbReadError: String? = null,
)


internal suspend fun loadDraftMeasurementConfig(
    draftId: String?,
    recoveryDraftId: String?,
    videoPathHint: String?,
    siteIdHint: String?,
    frozenConfigJson: String?,
    templates: List<SiteTemplate>,
    fallbackSite: SiteTemplate?,
    readDraft: suspend (String) -> RecordEntity?,
    configStore: com.sprint.data.DraftMeasurementConfigStore,
): DraftConfigLoad {
    var draft: RecordEntity? = null
    var dbReadError: String? = null
    if (draftId != null) {
        try {
            draft = readDraft(draftId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            dbReadError = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
        }
    }
    if (dbReadError != null) {
        return DraftConfigLoad(
            draft = null,
            resolved = null,
            videoPath = preferredDraftVideoPath(null, videoPathHint),
            dbReadError = dbReadError,
        )
    }

    val videoPath = preferredDraftVideoPath(draft?.videoUri, videoPathHint)
    val fromFrozen = frozenConfigJson?.let { json ->
        resolvedMeasurementFromSnapshotJson(
            json,
            site = templates.firstOrNull { it.id == siteIdHint } ?: fallbackSite,
        )
    }
    if (fromFrozen != null) {
        return DraftConfigLoad(draft, fromFrozen, videoPath)
    }
    val sidecarJson = listOfNotNull(draftId, recoveryDraftId, draft?.id)
        .distinct()
        .firstNotNullOfOrNull { id -> configStore.read(id) }
    val resolved = resolveDraftMeasurement(
        draft = draft,
        templates = templates,
        fallbackSite = fallbackSite,
        sidecarConfigJson = sidecarJson,
        siteIdHint = siteIdHint,
    )
    return DraftConfigLoad(draft, resolved, videoPath)
}

@Composable
private fun rememberDraftConfigLoad(
    draftId: String?,
    recoveryDraftId: String?,
    videoPathHint: String?,
    siteIdHint: String?,
    frozenConfigJson: String?,
    templates: List<SiteTemplate>,
    fallbackSite: SiteTemplate?,
    sprintRepo: SprintRepository,
    configStore: FileDraftMeasurementConfigStore,
    revision: Int,
): DraftConfigLoad? {
    val state by produceState<DraftConfigLoad?>(
        initialValue = null,
        draftId, recoveryDraftId, videoPathHint, siteIdHint, frozenConfigJson,
        templates, fallbackSite, sprintRepo, configStore, revision,
    ) {
        value = null
        val loaded = withContext(Dispatchers.IO) {
            loadDraftMeasurementConfig(
                draftId = draftId,
                recoveryDraftId = recoveryDraftId,
                videoPathHint = videoPathHint,
                siteIdHint = siteIdHint,
                frozenConfigJson = frozenConfigJson,
                templates = templates,
                fallbackSite = fallbackSite,
                readDraft = { id -> sprintRepo.byId(id) },
                configStore = configStore,
            )
        }
        value = loaded
    }
    return state
}

@Composable
private fun DraftConfigUnavailableScreen(
    videoPath: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "无法确定本次草稿的测量配置",
    body: String = "草稿分段距离或门线未在数据库与持久化配置快照中找到，已保持加载/未启动状态，绝不使用默认 10m 或默认门线启动分析。原视频已保留。",
    tag: String = "draftConfigUnavailable",
) {
    Column(
        modifier = modifier.fillMaxSize().background(SprintColors.Canvas).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, color = SprintColors.Ink, style = SprintType.HeadingMd)
        Text(
            body,
            color = SprintColors.Ink,
            style = SprintType.Body,
            modifier = Modifier.testTag(tag),
        )
        Text("视频位置：${videoPath ?: "未知"}", color = SprintColors.InkMuted, style = SprintType.Caption)
        SprintPrimaryButton(text = "重新加载配置", onClick = onRetry, modifier = Modifier.fillMaxWidth().testTag("draftConfigRetryButton"))
        SprintSecondaryButton(text = "返回", onClick = onBack, modifier = Modifier.fillMaxWidth())
    }
}

internal fun preferredDraftVideoPath(draftVideoUri: String?, destinationVideoPath: String?): String? = when {
    !destinationVideoPath.isNullOrBlank() && File(destinationVideoPath).isFile -> destinationVideoPath
    !draftVideoUri.isNullOrBlank() -> draftVideoUri
    else -> destinationVideoPath
}

internal fun analysisDestinationForDraft(
    draft: RecordEntity,
    configStore: DraftMeasurementConfigStore,
): SprintDestination.Analysis {
    val dbSnapshot = DraftConfigSnapshotCodec.decode(draft.configSnapshotJson)
    val sidecarSnapshot = DraftConfigSnapshotCodec.decode(configStore.read(draft.id))
    val snapshot = when {
        dbSnapshot == null -> sidecarSnapshot
        sidecarSnapshot == null -> dbSnapshot
        sidecarSnapshot.updatedAtEpochMs != dbSnapshot.updatedAtEpochMs ->
            if (sidecarSnapshot.updatedAtEpochMs > dbSnapshot.updatedAtEpochMs) sidecarSnapshot else dbSnapshot
        sidecarSnapshot.gatesVerified != dbSnapshot.gatesVerified ->
            if (sidecarSnapshot.gatesVerified) sidecarSnapshot else dbSnapshot
        else -> dbSnapshot
    }
    return SprintDestination.Analysis(
        draftId = draft.id,
        videoPath = draft.videoUri,
        recoveryDraftId = null,
        errorMessage = null,
        siteId = snapshot?.siteId?.takeIf { it.isNotBlank() },
    )
}

private fun frameNearTimestamp(videoPath: String?, timestampUs: Long): Pair<Long, Long> {
    val timeline = DraftAnalysisSessionCache.get(videoPath)?.frameTimeline.orEmpty()
    if (timeline.isEmpty()) return 0L to timestampUs
    val nearest = timeline.minByOrNull { kotlin.math.abs(it.timestampUs - timestampUs) }
    return nearest?.let { it.frameIndex to it.timestampUs } ?: (0L to timestampUs)
}

internal fun analysisDraftStatusMessage(
    draftId: String?,
    recoveryDraftId: String?,
    videoPath: String?,
    errorMessage: String?,
): String = buildString {
    when {
        draftId != null -> append("已写入本地草稿 ID：$draftId\n")
        errorMessage != null && !videoPath.isNullOrBlank() ->
            append("视频已保留，但草稿数据库写入失败。\n")
        else ->
            append("本次未生成已保存的视频草稿（例如预览模式、权限或相机启动受阻、或窗口内未启动录制）。\n")
    }
    if (recoveryDraftId != null) {
        append("恢复用草稿 ID（尚未写入数据库）：$recoveryDraftId\n")
    }
}

@Composable
fun SprintNavHost(
    modifier: Modifier = Modifier,
    initialDestination: SprintDestination = SprintDestination.Home(),
) {
    val context = LocalContext.current
    val backStack = rememberSaveable(saver = sprintBackStackSaver(initialDestination)) {
        mutableStateListOf(initialDestination)
    }
    val appViewModel: SprintAppViewModel = viewModel()
    val settingsRepo = appViewModel.settingsRepo
    val sprintRepo = appViewModel.sprintRepo
    val videoStore = appViewModel.videoStore
    val draftConfigStore = remember(context) { FileDraftMeasurementConfigStore(context) }

    val capabilitiesState = produceState<List<CameraCapability>>(initialValue = emptyList(), context) {
        value = withContext(Dispatchers.IO) { runCatching { Camera2Probe(context).probe() }.getOrDefault(emptyList()) }
    }
    val capabilities = capabilitiesState.value

    val templatesState = produceState<List<SiteTemplate>>(initialValue = emptyList(), settingsRepo) {
        settingsRepo.siteTemplates.collect { value = it }
    }
    val templates = templatesState.value
    val selectedSiteState = produceState<String?>(initialValue = null, settingsRepo) {
        settingsRepo.selectedSiteId.collect { value = it }
    }
    val selectedSiteId = selectedSiteState.value

    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    fun navigate(dest: SprintDestination) {
        backStack.add(dest)
    }

    fun switchTab(dest: SprintDestination) {
        backStack.clear()
        backStack.add(dest)
    }

    fun popBack() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun replaceCurrent(dest: SprintDestination) {
        if (backStack.isEmpty()) backStack.add(dest) else backStack[backStack.lastIndex] = dest
    }

    fun goHome() = switchTab(SprintDestination.Home())

    BackHandler(enabled = backStack.size > 1) { popBack() }

    val current = backStack.last()
    val orientationPolicy = screenOrientationPolicy(current)
    val activity = findActivity(context)
    DisposableEffect(activity) {
        val targetActivity = activity
        if (targetActivity == null) {
            onDispose { }
        } else {
            val previousOrientation = targetActivity.requestedOrientation
            onDispose {
                targetActivity.requestedOrientation = previousOrientation
            }
        }
    }
    DisposableEffect(orientationPolicy, activity) {
        val targetActivity = activity
        if (targetActivity != null) {
            targetActivity.requestedOrientation = when (orientationPolicy) {
                ScreenOrientationPolicy.SensorLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ScreenOrientationPolicy.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
        onDispose { }
    }
    val selectedTemplate = templates.firstOrNull { it.id == selectedSiteId } ?: templates.firstOrNull()
    var importInProgress by remember { mutableStateOf(false) }
    var importStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingDuplicateImport by remember { mutableStateOf<PendingDuplicateImport?>(null) }
    val videoSha256Cache = remember { VideoSha256Cache() }

    when (val dest = current) {
        is SprintDestination.Home -> {
            val homeEntryId = dest.entryId
            val importer = remember(context, sprintRepo, videoStore, draftConfigStore) {
                ImportedVideoImporter(context.applicationContext, sprintRepo, videoStore, draftConfigStore)
            }
            val latestPendingDuplicate by androidx.compose.runtime.rememberUpdatedState(pendingDuplicateImport)
            DisposableEffect(homeEntryId) {
                onDispose {
                    latestPendingDuplicate?.let { pending ->
                        runCatching { importer.discardStaged(pending.staged) }
                    }
                }
            }

            fun navigateToExistingRecordReReview(existing: RecordEntity, stagedToUse: StagedVideoImport?) {
                coroutineScope.launch {
                    val targetDest = withContext(Dispatchers.IO) {
                        val latest = sprintRepo.byId(existing.id)
                        if (latest == null || latest.status != RecordStatus.CONFIRMED) {
                            stagedToUse?.let { runCatching { importer.discardStaged(it) } }
                            null
                        } else if (stagedToUse != null) {
                            val stagedFile = stagedToUse.stagingFile
                            if (!stagedFile.isFile) {
                                runCatching { importer.discardStaged(stagedToUse) }
                                null
                            } else {
                                val (fi, ft) = findNearestVideoFrame(stagedFile.absolutePath, latest.startUs)
                                reReviewDestinationForRecord(
                                    latest,
                                    videoPath = stagedFile.absolutePath,
                                    stagedVideoPath = stagedFile.absolutePath,
                                    currentFrame = fi,
                                    currentFrameUs = ft,
                                ) ?: run {
                                    runCatching { importer.discardStaged(stagedToUse) }
                                    null
                                }
                            }
                        } else {
                            val existingVideoOk = !latest.videoDeleted && File(latest.videoUri).isFile
                            val (fi, ft) = if (existingVideoOk) {
                                findNearestVideoFrame(latest.videoUri, latest.startUs)
                            } else {
                                0L to (latest.startUs ?: 0L)
                            }
                            reReviewDestinationForRecord(
                                latest,
                                videoPath = if (existingVideoOk) latest.videoUri else stagedToUse?.stagingFile?.absolutePath ?: latest.videoUri,
                                currentFrame = fi,
                                currentFrameUs = ft,
                            )
                        }
                    }
                    if (targetDest != null) {
                        navigate(targetDest)
                    } else {
                        importStatusMessage = "该记录当前无法重新复核（需原视频可读且门线已确认），未进入复核"
                    }
                }
            }

            val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri == null || importInProgress || pendingDuplicateImport != null) return@rememberLauncherForActivityResult
                coroutineScope.launch {
                    importInProgress = true
                    importStatusMessage = "正在复制并检查是否已有记录（原视频保持不动）…"
                    var activeStaged: StagedVideoImport? = null
                    try {
                        val staged = withContext(Dispatchers.IO) { importer.stageFromUri(uri).getOrThrow() }
                        activeStaged = staged
                        val duplicate = withContext(Dispatchers.IO) {
                            val confirmed = sprintRepo.history()
                            val candidates = confirmed.map { rec ->
                                val file = File(rec.videoUri)
                                val fileAvailable = !rec.videoDeleted && file.isFile
                                val hash = if (fileAvailable) videoSha256Cache.sha256ForFile(file) else null
                                ExistingVideoCandidate(rec, hash, fileAvailable && hash != null)
                            }
                            VideoDuplicateMatcher.findMatchingConfirmedRecord(
                                stagedSha256 = staged.sha256,
                                stagedCreatedEpochMs = staged.resolvedTime.epochMs,
                                stagedDisplayName = staged.displayName,
                                candidates = candidates,
                            )
                        }
                        if (duplicate != null) {
                            importStatusMessage = null
                            pendingDuplicateImport = PendingDuplicateImport(staged, duplicate)
                            activeStaged = null
                        } else {
                            val imported = withContext(Dispatchers.IO) {
                                importer.commitStaged(staged, selectedTemplate).getOrThrow()
                            }
                            importStatusMessage = null
                            if (backStack.lastOrNull()?.entryId == homeEntryId) {
                                navigate(
                                    SprintDestination.ImportSetup(
                                        draftId = imported.draftId,
                                        videoPath = imported.videoPath,
                                        siteId = imported.siteId,
                                    ),
                                )
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        activeStaged?.let { runCatching { importer.discardStaged(it) } }
                        throw cancelled
                    } catch (failure: Throwable) {
                        activeStaged?.let { runCatching { importer.discardStaged(it) } }
                        importStatusMessage = "导入失败：${failure.message ?: "无法读取视频"}（相册原视频未改动）"
                    } finally {
                        importInProgress = false
                    }
                }
            }
            Box {
                HomeScreen(
                    selectedTemplate = selectedTemplate,
                    sprintRepo = sprintRepo,
                    onStartTest = { site -> navigate(SprintDestination.Confirm(site)) },
                    onCreateSite = { navigate(SprintDestination.Setup()) },
                    onOpenSettings = { navigate(SprintDestination.Settings()) },
                    onTab = { tab -> switchTab(tab) },
                    modifier = modifier,
                    onImportVideo = {
                        if (!importInProgress && pendingDuplicateImport == null) importLauncher.launch(arrayOf("video/*"))
                    },
                    importStatusMessage = importStatusMessage,
                    importInProgress = importInProgress,
                )
                pendingDuplicateImport?.let { prompt ->
                    val existing = prompt.existing
                    val seconds = existing.startUs?.let { s ->
                        existing.finishUs?.takeIf { f -> f > s }?.let { f -> (f - s) / 1_000_000.0 }
                    }
                    AlertDialog(
                        modifier = Modifier.testTag("importDuplicateDialog"),
                        onDismissRequest = {
                            importer.discardStaged(prompt.staged)
                            if (pendingDuplicateImport?.staged?.draftId == prompt.staged.draftId) {
                                pendingDuplicateImport = null
                            }
                        },
                        title = { Text("该视频已经有记录了", style = SprintType.HeadingSm) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("检测到这段视频已经解析并保存过正式记录：", color = SprintColors.Ink, style = SprintType.Body)
                                Text(
                                    buildString {
                                        append("训练日期：${formatFriendlyDateTime(existing.createdAtEpochMs)}\n")
                                        append("已保存成绩：${seconds?.let { String.format(Locale.US, "%.3f s", it) } ?: "—"} · ${existing.speedMps?.let { String.format(Locale.US, "%.2f m/s", it) } ?: "—"}\n")
                                        append("记录编号：${existing.id.take(8)}")
                                    },
                                    color = SprintColors.InkMuted,
                                    style = SprintType.DataNumber,
                                )
                                Text("是否需要重新复核已有记录？", color = SprintColors.Ink, style = SprintType.BodyMedium)
                            }
                        },
                        confirmButton = {
                            SprintPrimaryButton(
                                text = "复核已有记录",
                                onClick = {
                                    if (pendingDuplicateImport?.staged?.draftId != prompt.staged.draftId) return@SprintPrimaryButton
                                    pendingDuplicateImport = null
                                    importStatusMessage = null
                                    val originalVideoOk = !existing.videoDeleted && File(existing.videoUri).isFile
                                    if (originalVideoOk) {
                                        importer.discardStaged(prompt.staged)
                                        navigateToExistingRecordReReview(existing, stagedToUse = null)
                                    } else {
                                        navigateToExistingRecordReReview(existing, stagedToUse = prompt.staged)
                                    }
                                },
                                modifier = Modifier.testTag("importDuplicateReReviewButton"),
                            )
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SprintSecondaryButton(
                                    text = "仍作为新记录导入",
                                    onClick = {
                                        if (pendingDuplicateImport?.staged?.draftId != prompt.staged.draftId) return@SprintSecondaryButton
                                        pendingDuplicateImport = null
                                        coroutineScope.launch {
                                            importInProgress = true
                                            importStatusMessage = "正在导入视频（原视频保持不动）…"
                                            try {
                                                val imported = withContext(Dispatchers.IO) {
                                                    importer.commitStaged(prompt.staged, selectedTemplate).getOrThrow()
                                                }
                                                importStatusMessage = null
                                                if (backStack.lastOrNull()?.entryId == homeEntryId) {
                                                    navigate(
                                                        SprintDestination.ImportSetup(
                                                            draftId = imported.draftId,
                                                            videoPath = imported.videoPath,
                                                            siteId = imported.siteId,
                                                        ),
                                                    )
                                                }
                                            } catch (cancelled: CancellationException) {
                                                withContext(Dispatchers.IO) { importer.discardStaged(prompt.staged) }
                                                throw cancelled
                                            } catch (failure: Throwable) {
                                                withContext(Dispatchers.IO) { importer.discardStaged(prompt.staged) }
                                                importStatusMessage = "导入失败：${failure.message ?: "无法读取视频"}（相册原视频未改动）"
                                            } finally {
                                                importInProgress = false
                                            }
                                        }
                                    },
                                    tag = "importDuplicateImportAnywayButton",
                                )
                                SprintSecondaryButton(
                                    text = "取消",
                                    onClick = {
                                        importer.discardStaged(prompt.staged)
                                        if (pendingDuplicateImport?.staged?.draftId == prompt.staged.draftId) {
                                            pendingDuplicateImport = null
                                        }
                                    },
                                    tag = "importDuplicateCancelButton",
                                )
                            }
                        },
                    )
                }
            }
        }

        is SprintDestination.Sites -> SiteLibraryScreen(
            templates = templates,
            selectedSiteId = selectedTemplate?.id,
            onNewSite = { navigate(SprintDestination.Setup()) },
            onEditSite = { site -> navigate(SprintDestination.Setup(site.id)) },
            onReuseSite = { site ->
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        settingsRepo.setSelectedSiteId(site.id)
                        settingsRepo.markSiteUsed(site.id)
                    }
                    navigate(SprintDestination.Confirm(site))
                }
            },
            onCopySite = { site ->
                coroutineScope.launch(Dispatchers.IO) { settingsRepo.duplicateSiteTemplate(site.id) }
            },
            onDeleteSite = { site ->
                coroutineScope.launch(Dispatchers.IO) { settingsRepo.deleteSiteTemplate(site.id) }
            },
            onTab = { tab -> switchTab(tab) },
            modifier = modifier,
        )

        is SprintDestination.History -> HistoryDestinationContent(
            service = remember(sprintRepo) { HistoryQueryService(sprintRepo) },
            onOpenDetail = { recordId -> navigate(SprintDestination.HistoryDetail(recordId)) },
            onTab = { tab -> switchTab(tab) },
            modifier = modifier,
        )

        is SprintDestination.HistoryDetail -> {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var revision by remember(dest.entryId) { androidx.compose.runtime.mutableIntStateOf(0) }
            var notice by remember(dest.entryId) { mutableStateOf<String?>(null) }
            var recordActionInProgress by remember(dest.entryId) { mutableStateOf(false) }
            val loadState by produceState<HistoryDetailLoadState?>(null, dest.recordId, revision, sprintRepo) {
                value = null
                value = try {
                    val row = withContext(Dispatchers.IO) { sprintRepo.byId(dest.recordId) }
                    HistoryDetailLoadState(detail = row?.let { HistoryDetailMapper.from(it) }, notFound = row == null)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    HistoryDetailLoadState(error = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName)
                }
            }
            HistoryDetailScreen(
                detail = loadState?.detail,
                loading = loadState == null,
                queryError = loadState?.error,
                notFound = loadState?.notFound == true,
                noticeMessage = notice,
                onBack = { if (backStack.size > 1) popBack() else goHome() },
                onRetry = { revision++ },
                onDeleteVideoConfirmed = { recordId ->
                    scope.launch {
                        val summary = withContext(Dispatchers.IO) {
                            RecordVideoManager(sprintRepo, videoStore).deleteConfirmedVideo(recordId, confirmed = true)
                        }
                        notice = formatVideoDeleteDetailNotice(summary)
                        revision++
                    }
                },
                onDeleteRecord = { recordId ->
                    if (!recordActionInProgress) {
                        recordActionInProgress = true
                        scope.launch {
                            val deleted = try {
                                withContext(Dispatchers.IO) { sprintRepo.deleteConfirmedRecord(recordId) }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                false
                            }
                            if (deleted) {
                                if (backStack.size > 1) popBack() else goHome()
                            } else {
                                notice = "未删除该记录，原视频与数据已保留"
                                revision++
                                recordActionInProgress = false
                            }
                        }
                    }
                },
                onReReview = { recordId ->
                    if (!recordActionInProgress) {
                        recordActionInProgress = true
                        scope.launch {
                            try {
                                val targetDest = withContext(Dispatchers.IO) {
                                    val row = sprintRepo.byId(recordId)
                                    if (row == null) {
                                        null
                                    } else {
                                        val videoOk = !row.videoDeleted && File(row.videoUri).isFile
                                        val (fi, ft) = if (videoOk) findNearestVideoFrame(row.videoUri, row.startUs) else (0L to (row.startUs ?: 0L))
                                        reReviewDestinationForRecord(row, currentFrame = fi, currentFrameUs = ft)
                                    }
                                }
                                if (targetDest != null) {
                                    navigate(targetDest)
                                } else {
                                    notice = "该记录当前无法重新复核（需为已确认记录、原视频可读且门线已确认）"
                                    revision++
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Throwable) {
                                notice = "打开重新复核失败：${failure.message ?: failure.javaClass.simpleName}"
                                revision++
                            } finally {
                                recordActionInProgress = false
                            }
                        }
                    }
                },
                modifier = modifier,
            )
        }

        is SprintDestination.Storage -> StorageDestinationContent(
            sprintRepo = sprintRepo,
            videoStore = videoStore,
            draftConfigStore = draftConfigStore,
            onOpenAnalysis = { destination -> navigate(destination) },
            onBack = { if (backStack.size > 1) popBack() else goHome() },
            modifier = modifier,
        )

        is SprintDestination.Settings -> GlobalSettingsScreen(
            settingsRepo = settingsRepo,
            capabilities = capabilities,
            onOpenDiagnostics = { navigate(SprintDestination.Diagnostics()) },
            onOpenStorage = { navigate(SprintDestination.Storage()) },
            onBack = { popBack() },
            modifier = modifier,
        )

        is SprintDestination.Diagnostics -> {
            Column(modifier = modifier.fillMaxSize().background(SprintColors.Canvas)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(SprintShapes.Sm)
                            .clickable(onClick = ::popBack)
                            .testTag("diagnosticsBack"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
                    }
                    Text("相机能力诊断", color = SprintColors.Ink, style = SprintType.HeadingSm)
                }
                CameraDiagnosticsScreen(
                    capabilities = capabilities,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is SprintDestination.Setup -> {
            val template = dest.siteId?.let { id -> templates.firstOrNull { it.id == id } }
            val inputs by produceState<Triple<TimingConfig, TimingConfig, TimingConfig?>?>(
                initialValue = null,
                dest.entryId,
                template?.id,
            ) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        Triple(
                            settingsRepo.globalConfig.first(),
                            settingsRepo.siteConfig(template?.id ?: "default_site").first(),
                            settingsRepo.sessionConfig.first(),
                        )
                    }.getOrElse { Triple(TimingConfig(), TimingConfig(), null) }
                }
            }
            val loaded = inputs
            if (loaded == null) {
                LoadingScreen()
            } else {
                val vm = viewModel<SiteSetupViewModel>(key = "setup-${dest.entryId}") {
                    SiteSetupViewModel(
                        initialTemplate = template,
                        initialGlobalTiming = loaded.first,
                        initialSiteTiming = if (template != null) {
                            TimingConfig(template.prepSeconds, template.windowSeconds)
                        } else {
                            null
                        },
                        initialSessionTiming = loaded.third,
                        initialCapabilities = capabilities,
                    )
                }
                LaunchedEffect(vm, capabilities) { vm.updateCapabilities(capabilities) }
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = { saved ->
                        coroutineScope.launch { settingsRepo.setSelectedSiteId(saved.id) }
                        replaceCurrent(SprintDestination.Confirm(saved))
                    },
                    onCancel = { popBack() },
                    onSaveTemplate = { saved ->
                        settingsRepo.upsertSiteTemplate(saved)
                        settingsRepo.setSiteConfig(
                            saved.id,
                            TimingConfig(saved.prepSeconds, saved.windowSeconds),
                        )
                    },
                    onPersistGlobalTiming = { cfg -> settingsRepo.setGlobalConfig(cfg) },
                    onPersistSiteTiming = { id, cfg -> settingsRepo.setSiteConfig(id, cfg) },
                    onPersistSessionTiming = { cfg ->
                        if (cfg != null) settingsRepo.setSessionConfig(cfg) else settingsRepo.clearSessionConfig()
                    },
                    modifier = modifier,
                )
            }
        }

        is SprintDestination.ImportSetup -> {
            val loadedState by produceState<Triple<DraftConfigSnapshot?, String?, Boolean>?>(initialValue = null, dest.entryId) {
                value = withContext(Dispatchers.IO) {
                    try {
                        val draft = sprintRepo.byId(dest.draftId)
                        val snapshot = DraftConfigSnapshotCodec.decode(draftConfigStore.read(dest.draftId))
                        Triple(
                            snapshot,
                            if (snapshot == null) "无法读取导入视频的门线配置，视频与草稿已保留。" else null,
                            draft != null && draft.status != RecordStatus.CONFIRMED,
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        Triple(null, "读取视频配置失败：${failure.message ?: failure.javaClass.simpleName}；视频已保留。", false)
                    }
                }
            }
            val loaded = loadedState
            val snapshot = loaded?.first
            when {
                loaded == null -> ImportSetupStatusScreen(
                    message = "正在读取视频配置…",
                    onBack = { popBack() },
                    modifier = modifier,
                    backTag = "importSetupLoadBackButton",
                )
                snapshot == null -> ImportSetupStatusScreen(
                    message = loaded.second ?: "无法读取导入视频配置，视频与草稿已保留。",
                    onBack = { popBack() },
                    modifier = modifier,
                    backTag = "importSetupLoadErrorBack",
                )
                !loaded.third -> ImportSetupStatusScreen(
                    message = "草稿不存在或已是正式成绩，无法继续标定；视频已保留。",
                    onBack = { popBack() },
                    modifier = modifier,
                    backTag = "importSetupLoadErrorBack",
                )
                else -> {
                    val baseSite = templates.firstOrNull { it.id == dest.siteId }
                        ?: templates.firstOrNull { it.id == snapshot.siteId }
                        ?: selectedTemplate
                    var confirmSaving by remember(dest.entryId) { mutableStateOf(false) }
                    var confirmError by remember(dest.entryId) { mutableStateOf<String?>(null) }

                    ImportFootAnchorWorkspace(
                        draftId = dest.draftId,
                        videoPath = dest.videoPath,
                        initialSnapshot = snapshot,
                        baseSite = baseSite,
                        externalErrorMessage = confirmError,
                        onCancel = { popBack() },
                        onConfirmState = { setupState, anchorMethod, anchorTimestampsUs ->
                            if (!confirmSaving) {
                                coroutineScope.launch {
                                    confirmSaving = true
                                    confirmError = null
                                    try {
                                        val existingRow = withContext(Dispatchers.IO) { sprintRepo.byId(dest.draftId) }
                                        if (existingRow == null || existingRow.status == RecordStatus.CONFIRMED) {
                                            confirmError = "草稿不存在或已是正式成绩，无法继续标定"
                                            return@launch
                                        }
                                        val previousRawJson = withContext(Dispatchers.IO) {
                                            draftConfigStore.read(dest.draftId)
                                        }
                                        val previousSnapshot = DraftConfigSnapshotCodec.decode(previousRawJson) ?: snapshot
                                        val confirmedSnapshot = buildConfirmedImportedSnapshot(
                                            previousSnapshot = previousSnapshot,
                                            state = setupState,
                                            nowEpochMs = maxOf(
                                                System.currentTimeMillis(),
                                                previousSnapshot.updatedAtEpochMs + 1L,
                                            ),
                                        )?.copy(
                                            gateAnchorMethod = anchorMethod,
                                            gateAnchorFrameTimestampsUs = anchorTimestampsUs,
                                        )
                                        if (confirmedSnapshot == null) {
                                            confirmError = validateGateCalibrationForSave(
                                                frameLoaded = true,
                                                gates = setupState.gates,
                                                direction = setupState.direction,
                                            ).reasons.firstOrNull()
                                                ?: setupState.gateValidation.warnings.firstOrNull()
                                                ?: "门线几何校验未通过"
                                            return@launch
                                        }
                                        val json = DraftConfigSnapshotCodec.encode(confirmedSnapshot)
                                        val protocolTarget = checkNotNull(confirmedSnapshot.target)
                                        val protocolRunUpCm = checkNotNull(confirmedSnapshot.runUpCm)
                                        val protocolDistanceMm = checkNotNull(confirmedSnapshot.distanceMm)
                                        val protocol = ProtocolKey(protocolTarget, protocolRunUpCm, protocolDistanceMm)
                                        val synchronized = withContext(NonCancellable + Dispatchers.IO) {
                                            val sidecarOk = runCatching { draftConfigStore.write(dest.draftId, json) }
                                                .getOrDefault(false)
                                            val updatedRow = if (sidecarOk) {
                                                runCatching {
                                                    sprintRepo.updateDraftMeasurementConfig(dest.draftId, protocol, json)
                                                }.getOrNull()
                                            } else {
                                                null
                                            }
                                            val persistedSnapshot = if (sidecarOk) {
                                                DraftConfigSnapshotCodec.decode(
                                                    runCatching { draftConfigStore.read(dest.draftId) }.getOrNull(),
                                                )
                                            } else {
                                                null
                                            }
                                            val ok = sidecarOk && updatedRow != null &&
                                                updatedRow.configSnapshotJson == json &&
                                                updatedRow.target == protocolTarget.name &&
                                                updatedRow.distanceMm == confirmedSnapshot.distanceMm &&
                                                updatedRow.runUpCm == confirmedSnapshot.runUpCm &&
                                                persistedSnapshot != null &&
                                                persistedSnapshot.gatesVerified &&
                                                persistedSnapshot.gates == confirmedSnapshot.gates
                                            if (!ok && previousRawJson != null) {
                                                runCatching { draftConfigStore.write(dest.draftId, previousRawJson) }
                                            }
                                            ok
                                        }
                                        if (synchronized) {
                                            if (backStack.lastOrNull()?.entryId == dest.entryId) {
                                                replaceCurrent(
                                                    SprintDestination.Analysis(
                                                        draftId = dest.draftId,
                                                        videoPath = dest.videoPath,
                                                        siteId = snapshot.siteId.takeIf { id -> templates.any { it.id == id } },
                                                    ),
                                                )
                                            }
                                        } else {
                                            confirmError = "门线快照与数据库同步未完成，未启动分析；侧车已尝试恢复原配置，视频与草稿已保留，请重试确认或稍后在存储页继续"
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Throwable) {
                                        confirmError = "保存门线配置失败：${failure.message ?: failure.javaClass.simpleName}；视频与草稿已保留"
                                    } finally {
                                        confirmSaving = false
                                    }
                                }
                            }
                        },
                        modifier = modifier,
                    )
                }
            }
        }

        is SprintDestination.Confirm -> {
            val inputs by produceState<Pair<TimingConfig, TimingConfig?>?>(initialValue = null, dest.entryId) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        Pair(settingsRepo.globalConfig.first(), settingsRepo.sessionConfig.first())
                    }.getOrElse { Pair(TimingConfig(), null) }
                }
            }
            val loaded = inputs
            if (loaded == null) {
                LoadingScreen()
            } else {
                val vm = viewModel<SiteSetupViewModel>(key = "confirm-${dest.entryId}") {
                    SiteSetupViewModel(
                        initialTemplate = dest.site,
                        initialGlobalTiming = loaded.first,
                        initialSessionTiming = loaded.second,
                        initialCapabilities = capabilities,
                    )
                }
                LaunchedEffect(vm, capabilities) { vm.updateCapabilities(capabilities) }
                TemplateConfirmScreen(
                    viewModel = vm,
                    onConfirm = {
                        coroutineScope.launch {
                            val latest = withContext(Dispatchers.IO) {
                                runCatching {
                                    settingsRepo.siteTemplates.first().firstOrNull { it.id == dest.site.id }
                                }.getOrNull()
                            } ?: dest.site
                            runCatching { settingsRepo.markSiteUsed(latest.id) }
                            navigate(SprintDestination.Capture(latest))
                        }
                    },
                    onBack = { popBack() },
                    onSaveTemplate = { updated ->
                        settingsRepo.upsertSiteTemplate(updated)
                        settingsRepo.setSiteConfig(updated.id, TimingConfig(updated.prepSeconds, updated.windowSeconds))
                    },
                    onPersistSessionTiming = { cfg ->
                        if (cfg != null) settingsRepo.setSessionConfig(cfg) else settingsRepo.clearSessionConfig()
                    },
                    onOpenDiagnostics = { navigate(SprintDestination.Diagnostics()) },
                    modifier = modifier,
                )
            }
        }

        is SprintDestination.Capture -> {
            val timingState = produceState<TimingConfig?>(initialValue = null, dest.entryId) {
                value = withContext(Dispatchers.IO) {
                    runCatching { settingsRepo.effectiveConfig(dest.site.id).first() }
                        .getOrDefault(TimingConfig(dest.site.prepSeconds, dest.site.windowSeconds))
                }
            }
            val timing = timingState.value
            if (timing == null) {
                LoadingScreen()
            } else {
                CaptureDestinationContent(
                    site = dest.site,
                    timing = timing,
                    capabilities = capabilities,
                    entryId = dest.entryId,
                    draftStore = remember(dest.site.id, timing, draftConfigStore) {
                        CaptureDraftStore(dest.site, timing, sprintRepo, videoStore, configStore = draftConfigStore)
                    },
                    onFinished = { completion ->
                        backStack.removeAt(backStack.lastIndex)
                        backStack.add(
                            SprintDestination.Analysis(
                                draftId = completion.draftId,
                                recoveryDraftId = completion.recoveryDraftId,
                                videoPath = completion.videoPath,
                                errorMessage = completion.errorMessage,
                                siteId = dest.site.id,
                            ),
                        )
                    },
                    onExit = { goHome() },
                    onOpenDiagnostics = { navigate(SprintDestination.Diagnostics()) },
                    modifier = modifier,
                )
            }
        }

        is SprintDestination.Analysis -> {
            var configRevision by remember(dest.entryId) { mutableStateOf(0) }
            val load = rememberDraftConfigLoad(
                draftId = dest.draftId,
                recoveryDraftId = dest.recoveryDraftId,
                videoPathHint = dest.videoPath,
                siteIdHint = dest.siteId,
                frozenConfigJson = null,
                templates = templates,
                fallbackSite = selectedTemplate,
                sprintRepo = sprintRepo,
                configStore = draftConfigStore,
                revision = configRevision,
            )
            val resolved = load?.resolved
            when {
                load == null -> LoadingScreen(text = "正在加载草稿测量配置…")
                load.dbReadError != null -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                    title = "草稿数据库读取失败",
                    body = "读取草稿数据库出现异常（${load.dbReadError}）。已停止启动分析且不走侧车恢复绕过 DB 同步；原视频已保留，请重试数据库读取。",
                    tag = "draftDbReadError",
                )
                resolved == null || load.videoPath.isNullOrBlank() -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                )
                else -> {
                    val effectiveDraftId = dest.draftId ?: load.draft?.id ?: dest.recoveryDraftId
                    val captureWarning = if (dest.errorMessage != null || dest.recoveryDraftId != null || dest.draftId == null || !resolved.gatesVerified) {
                        buildString {
                            if (dest.errorMessage != null || dest.recoveryDraftId != null || dest.draftId == null) {
                                append(
                                    analysisDraftStatusMessage(
                                        draftId = dest.draftId,
                                        recoveryDraftId = dest.recoveryDraftId,
                                        videoPath = load.videoPath,
                                        errorMessage = dest.errorMessage,
                                    ),
                                )
                                if (dest.errorMessage != null) append("错误详情：${dest.errorMessage}\n")
                            }
                            if (!resolved.gatesVerified) {
                                append(resolved.gateSourceNote ?: "门线未确认")
                            } else {
                                append("草稿与持久化配置已加载；保存成绩前将使用本次冻结配置快照。")
                            }
                        }
                    } else {
                        null
                    }

                    AnalysisDestination(
                        draftId = effectiveDraftId,
                        initialVideoPath = load.videoPath,
                        recoveryDraftId = dest.recoveryDraftId,
                        initialCaptureWarning = captureWarning,
                        resolved = resolved,
                        sprintRepo = sprintRepo,
                        configStore = draftConfigStore,
                        onOpenResult = { candidate, reviewed, candidateCount, frozenJson ->
                            navigate(
                                SprintDestination.Result(
                                    draftId = effectiveDraftId,
                                    videoPath = load.videoPath,
                                    startUs = candidate.start.timestampUs,
                                    finishUs = candidate.finish.timestampUs,
                                    reviewed = reviewed,
                                    lowConfidence = ReviewPolicy.requiresReview(candidate),
                                    candidateCount = candidateCount,
                                    suggestedStartUs = candidate.start.timestampUs,
                                    suggestedFinishUs = candidate.finish.timestampUs,
                                    trackId = candidate.trackId,
                                    siteId = resolved.site?.id,
                                    frozenConfigJson = frozenJson,
                                ),
                            )
                        },
                        onOpenReview = { target, candidateCount, frozenJson ->
                            navigate(
                                SprintDestination.Review(
                                    draftId = effectiveDraftId,
                                    videoPath = load.videoPath,
                                    startUs = target.startUs,
                                    finishUs = target.finishUs,
                                    currentFrame = target.currentFrame,
                                    currentFrameUs = target.currentFrameUs,
                                    suggestedStartUs = target.suggestedStartUs,
                                    suggestedFinishUs = target.suggestedFinishUs,
                                    lowConfidence = target.lowConfidence,
                                    candidateCount = candidateCount,
                                    trackId = target.trackId,
                                    frozenConfigJson = frozenJson,
                                ),
                            )
                        },
                        onExit = { if (backStack.size > 1) popBack() else goHome() },
                        modifier = modifier,
                    )
                }
            }
        }

        is SprintDestination.Result -> {
            var configRevision by remember(dest.entryId) { mutableStateOf(0) }
            val load = rememberDraftConfigLoad(
                draftId = dest.draftId,
                recoveryDraftId = null,
                videoPathHint = dest.videoPath,
                siteIdHint = dest.siteId,
                frozenConfigJson = dest.frozenConfigJson,
                templates = templates,
                fallbackSite = selectedTemplate,
                sprintRepo = sprintRepo,
                configStore = draftConfigStore,
                revision = configRevision,
            )
            val resolved = load?.resolved
            when {
                load == null -> LoadingScreen(text = "正在加载成绩测量配置…")
                load.dbReadError != null -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                    title = "草稿数据库读取失败，禁止保存",
                    body = "读取草稿数据库出现异常（${load.dbReadError}）。已停止加载成绩与保存流程，不绕过 DB 同步；原视频已保留，请重试。",
                    tag = "draftDbReadError",
                )
                resolved == null -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                )
                else -> ResultDestination(
                    draftId = dest.draftId,
                    videoPath = load.videoPath,
                    startUs = dest.startUs ?: load.draft?.startUs,
                    finishUs = dest.finishUs ?: load.draft?.finishUs,
                    reviewed = dest.reviewed,
                    lowConfidence = dest.lowConfidence,
                    candidateCount = dest.candidateCount,
                    suggestedStartUs = dest.suggestedStartUs,
                    suggestedFinishUs = dest.suggestedFinishUs,
                    trackId = dest.trackId,
                    resolved = resolved,
                    sprintRepo = sprintRepo,
                    videoStore = videoStore,
                    configStore = draftConfigStore,
                    onOpenReview = { s, f, sugS, sugF ->
                        val (frameIdx, frameTs) = frameNearTimestamp(load.videoPath, s)
                        navigate(
                            SprintDestination.Review(
                                draftId = dest.draftId,
                                videoPath = load.videoPath,
                                startUs = s.takeIf { f > s },
                                finishUs = f.takeIf { f > s },
                                currentFrame = frameIdx,
                                currentFrameUs = frameTs,
                                suggestedStartUs = sugS,
                                suggestedFinishUs = sugF,
                                lowConfidence = dest.lowConfidence,
                                candidateCount = dest.candidateCount,
                                trackId = dest.trackId,
                                frozenConfigJson = resolved.configSnapshotJson,
                            ),
                        )
                    },
                    onRetest = { site ->
                        val target = site ?: selectedTemplate
                        if (target != null) navigate(SprintDestination.Confirm(target)) else goHome()
                    },
                    onDeletedOrFinished = { goHome() },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    onGoHome = { goHome() },
                    modifier = modifier,
                )
            }
        }

        is SprintDestination.Review -> {
            var configRevision by remember(dest.entryId) { mutableStateOf(0) }
            val load = rememberDraftConfigLoad(
                draftId = dest.draftId,
                recoveryDraftId = null,
                videoPathHint = dest.videoPath,
                siteIdHint = null,
                frozenConfigJson = dest.frozenConfigJson,
                templates = templates,
                fallbackSite = selectedTemplate,
                sprintRepo = sprintRepo,
                configStore = draftConfigStore,
                revision = configRevision,
            )
            val resolved = load?.resolved
            when {
                load == null -> LoadingScreen(text = "正在加载复核测量配置…")
                load.dbReadError != null -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                    title = "草稿数据库读取失败",
                    body = "读取草稿数据库出现异常（${load.dbReadError}）。已停止进入复核保存链路，不绕过 DB 同步；原视频已保留，请重试。",
                    tag = "draftDbReadError",
                )
                resolved == null || load.videoPath.isNullOrBlank() -> DraftConfigUnavailableScreen(
                    videoPath = load.videoPath,
                    onRetry = { configRevision++ },
                    onBack = { if (backStack.size > 1) popBack() else goHome() },
                    modifier = modifier,
                )
                else -> {
                    val videoPath = load.videoPath
                    val cachedAnalysis = remember(videoPath) { DraftAnalysisSessionCache.get(videoPath) }
                    val timeline = cachedAnalysis?.frameTimeline.orEmpty()
                    val hipSamples = remember(cachedAnalysis, dest.trackId) {
                        if (dest.trackId != null) {
                            cachedAnalysis?.trackSamples?.filter { it.trackId == dest.trackId }.orEmpty()
                        } else {
                            emptyList()
                        }
                    }
                    val initialFrameTs = timeline.firstOrNull { it.frameIndex == dest.currentFrame }?.timestampUs ?: dest.currentFrameUs
                    val vm: ReviewViewModel = viewModel(
                        key = "review-vm-${dest.entryId}",
                        factory = object : ViewModelProvider.Factory {
                            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                                @Suppress("UNCHECKED_CAST")
                                return ReviewViewModel(
                                    distanceM = resolved.distanceM,
                                    initialStartUs = dest.startUs,
                                    initialFinishUs = dest.finishUs,
                                    initialCurrentFrameIndex = dest.currentFrame,
                                    initialCurrentFrameTimestampUs = initialFrameTs,
                                    suggestedStartUs = dest.suggestedStartUs,
                                    suggestedFinishUs = dest.suggestedFinishUs,
                                    timeline = timeline,
                                    initiallyReviewed = dest.reReviewRecordId != null,
                                    savedStateHandle = extras.createSavedStateHandle(),
                                ) as T
                            }
                        },
                    )
                    val loadTimeline: suspend () -> List<FrameTime> = remember(videoPath, timeline) {
                        {
                            when {
                                timeline.isNotEmpty() -> timeline
                                else -> readVideoTimelineIndex(File(videoPath))
                            }
                        }
                    }

                    val reviewScope = androidx.compose.runtime.rememberCoroutineScope()
                    var reReviewSaving by remember(dest.entryId) { mutableStateOf(false) }
                    var reReviewError by remember(dest.entryId) { mutableStateOf<String?>(null) }
                    var reReviewCommitted by remember(dest.entryId) { mutableStateOf(false) }
                    DisposableEffect(dest.entryId) {
                        onDispose {
                            val stagedPath = dest.reReviewStagedVideoPath
                            if (stagedPath != null && !reReviewCommitted) {
                                runCatching {
                                    val stagingDir = File(context.filesDir, "import_staging").canonicalFile
                                    val f = File(stagedPath).canonicalFile
                                    if (f.parentFile == stagingDir) f.delete()
                                }
                            }
                        }
                    }

                    Box(modifier = modifier.fillMaxSize()) {
                        ReviewDestination(
                            viewModel = vm,
                            gates = resolved.gates,
                            videoPath = videoPath,
                            hipSamples = hipSamples,
                            lowConfidence = if (dest.reReviewRecordId != null) false else dest.lowConfidence,
                            gatesVerified = resolved.gatesVerified,
                            distanceMeters = resolved.distanceM,
                            onLoadTimeline = loadTimeline,
                            onConfirm = { confirmedStart, confirmedFinish ->
                                val reReviewId = dest.reReviewRecordId
                                if (reReviewId == null) {
                                    val confirmedResult = SprintDestination.Result(
                                        draftId = dest.draftId,
                                        videoPath = videoPath,
                                        startUs = confirmedStart,
                                        finishUs = confirmedFinish,
                                        reviewed = true,
                                        lowConfidence = dest.lowConfidence,
                                        candidateCount = dest.candidateCount,
                                        suggestedStartUs = dest.suggestedStartUs,
                                        suggestedFinishUs = dest.suggestedFinishUs,
                                        trackId = dest.trackId,
                                        siteId = resolved.site?.id,
                                        frozenConfigJson = resolved.configSnapshotJson,
                                    )
                                    val previous = backStack.getOrNull(backStack.lastIndex - 1)
                                    if (previous is SprintDestination.Result) {
                                        backStack[backStack.lastIndex - 1] = confirmedResult
                                        backStack.removeAt(backStack.lastIndex)
                                    } else {
                                        replaceCurrent(confirmedResult)
                                    }
                                } else if (!reReviewSaving) {
                                    reReviewSaving = true
                                    reReviewError = null
                                    reviewScope.launch {
                                        val errorMessage: String? = withContext(NonCancellable + Dispatchers.IO) {
                                            var newlyFinalizedPath: String? = null
                                            try {
                                                val current = sprintRepo.byId(reReviewId)
                                                if (current == null || current.status != RecordStatus.CONFIRMED) {
                                                    "该记录不存在或已不再是正式成绩，未保存"
                                                } else {
                                                    val finalVideoUri: String = if (dest.reReviewStagedVideoPath != null) {
                                                        val stagedFile = File(dest.reReviewStagedVideoPath)
                                                        if (!stagedFile.isFile) {
                                                            throw IllegalStateException("复核用的暂存视频已不存在，请重新导入后再试")
                                                        }
                                                        val finalized = videoStore.finalizeVideo(UUID.randomUUID().toString(), stagedFile)
                                                        newlyFinalizedPath = finalized.absolutePath
                                                        finalized.absolutePath
                                                    } else {
                                                        if (!File(videoPath).isFile) throw IllegalStateException("原视频文件当前不可读，未保存")
                                                        videoPath
                                                    }
                                                    val speed = SprintResult.fromDistance(resolved.distanceM, confirmedStart, confirmedFinish).speedMps
                                                    val newUpdatedAt = maxOf(System.currentTimeMillis(), current.updatedAtEpochMs + 1L)
                                                    val baseSnap = DraftConfigSnapshotCodec.decode(current.configSnapshotJson)
                                                    val updatedJson = if (baseSnap != null) {
                                                        DraftConfigSnapshotCodec.encode(baseSnap.copy(updatedAtEpochMs = newUpdatedAt))
                                                    } else {
                                                        current.configSnapshotJson
                                                    }
                                                    sprintRepo.reconfirmReviewed(
                                                        id = reReviewId,
                                                        startUs = confirmedStart,
                                                        finishUs = confirmedFinish,
                                                        speedMps = speed,
                                                        videoUri = finalVideoUri,
                                                        configSnapshotJson = updatedJson,
                                                        reviewed = true,
                                                        updatedAtEpochMs = newUpdatedAt,
                                                    )
                                                    runCatching { draftConfigStore.write(reReviewId, updatedJson) }
                                                    null
                                                }
                                            } catch (cancelled: CancellationException) {
                                                newlyFinalizedPath?.let { p -> runCatching { videoStore.deleteOwnedFile(p) } }
                                                throw cancelled
                                            } catch (failure: Throwable) {
                                                newlyFinalizedPath?.let { p -> runCatching { videoStore.deleteOwnedFile(p) } }
                                                "保存复核修改失败：${failure.message ?: failure.javaClass.simpleName}。原成绩未改动，可重试"
                                            }
                                        }
                                        reReviewSaving = false
                                        if (errorMessage == null) {
                                            reReviewCommitted = true
                                            val prev = backStack.getOrNull(backStack.lastIndex - 1)
                                            if (prev is SprintDestination.HistoryDetail && prev.recordId == reReviewId) {
                                                popBack()
                                            } else {
                                                replaceCurrent(SprintDestination.HistoryDetail(reReviewId))
                                            }
                                        } else {
                                            reReviewError = errorMessage
                                        }
                                    }
                                }
                            },
                            onBack = { if (backStack.size > 1) popBack() else goHome() },
                            modifier = Modifier.fillMaxSize(),
                        )
                        val bannerText = when {
                            reReviewSaving -> "正在保存复核修改…"
                            else -> reReviewError
                        }
                        if (bannerText != null) {
                            Text(
                                text = bannerText,
                                color = if (reReviewError != null && !reReviewSaving) SprintColors.AccentOrange else SprintColors.CameraInk,
                                style = SprintType.BodyMedium,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 52.dp, start = 16.dp, end = 16.dp)
                                    .background(SprintColors.CameraSurface, SprintShapes.Sm)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag(if (reReviewSaving) "reReviewSaving" else "reReviewSaveError"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportSetupStatusScreen(
    message: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backTag: String,
) {
    BackHandler { onBack() }
    Box(
        modifier = modifier.fillMaxSize().background(SprintColors.CameraCanvas).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(message, color = SprintColors.CameraInk, style = SprintType.Body)
            SprintSecondaryButton(
                text = "返回首页（视频已保留）",
                onClick = onBack,
                dark = true,
                tag = backTag,
            )
        }
    }
}

private fun sprintBackStackSaver(
    initialDestination: SprintDestination,
): Saver<SnapshotStateList<SprintDestination>, ArrayList<String>> = Saver(
    save = { stack -> ArrayList(stack.map(::encodeDestination)) },
    restore = { encoded ->
        mutableStateListOf<SprintDestination>().also { stack ->
            encoded.mapNotNullTo(stack, ::decodeDestination)
            if (stack.isEmpty()) stack.add(initialDestination)
        }
    },
)

internal fun encodeDestination(destination: SprintDestination): String {
    val nullable: (String?) -> String = { it?.let(::encodeNavigationText) ?: "-" }
    val nullableLong: (Long?) -> String = { it?.toString() ?: "-" }
    val nullableInt: (Long?) -> String = nullableLong
    return when (destination) {
        is SprintDestination.Home -> "H|${destination.entryId}"
        is SprintDestination.Sites -> "S|${destination.entryId}"
        is SprintDestination.History -> "Y|${destination.entryId}"
        is SprintDestination.HistoryDetail -> "HD|${destination.entryId}|${encodeNavigationText(destination.recordId)}"
        is SprintDestination.Storage -> "M|${destination.entryId}"
        is SprintDestination.Settings -> "T|${destination.entryId}"
        is SprintDestination.Diagnostics -> "D|${destination.entryId}"
        is SprintDestination.Setup -> "P|${destination.entryId}|${destination.siteId ?: "-"}"
        is SprintDestination.ImportSetup ->
            "IS|${destination.entryId}|${encodeNavigationText(destination.draftId)}|" +
                "${encodeNavigationText(destination.videoPath)}|${nullable(destination.siteId)}"
        is SprintDestination.Confirm ->
            "F|${destination.entryId}|${encodeNavigationText(SiteTemplateCodec.encodeList(listOf(destination.site)))}"
        is SprintDestination.Capture ->
            "C|${destination.entryId}|${encodeNavigationText(SiteTemplateCodec.encodeList(listOf(destination.site)))}"
        is SprintDestination.Analysis ->
            "A|${destination.entryId}|${nullable(destination.draftId)}|${nullable(destination.videoPath)}|" +
                "${nullable(destination.recoveryDraftId)}|${nullable(destination.errorMessage)}|${nullable(destination.siteId)}"
        is SprintDestination.Result ->
            listOf(
                "R",
                destination.entryId,
                nullable(destination.draftId),
                nullable(destination.videoPath),
                nullableLong(destination.startUs),
                nullableLong(destination.finishUs),
                destination.reviewed.toString(),
                destination.lowConfidence.toString(),
                destination.candidateCount.toString(),
                nullableLong(destination.suggestedStartUs),
                nullableLong(destination.suggestedFinishUs),
                nullableLong(destination.trackId),
                nullable(destination.siteId),
                nullable(destination.frozenConfigJson),
            ).joinToString("|")
        is SprintDestination.Review ->
            listOf(
                "V",
                destination.entryId,
                nullable(destination.draftId),
                nullable(destination.videoPath),
                nullableLong(destination.startUs),
                nullableLong(destination.finishUs),
                destination.currentFrame.toString(),
                destination.currentFrameUs.toString(),
                nullableLong(destination.suggestedStartUs),
                nullableLong(destination.suggestedFinishUs),
                destination.lowConfidence.toString(),
                destination.candidateCount.toString(),
                nullableLong(destination.trackId),
                nullable(destination.frozenConfigJson),
                nullable(destination.reReviewRecordId),
                nullable(destination.reReviewStagedVideoPath),
            ).joinToString("|")
    }
}

internal fun decodeDestination(encoded: String): SprintDestination? = runCatching {
    val parts = encoded.split('|')
    val nullable: (String) -> String? = { value ->
        value.takeUnless { it == "-" }?.let(::decodeNavigationText)
    }
    val nullableLong: (String?) -> Long? = { value ->
        value?.takeUnless { it == "-" }?.toLongOrNull()
    }
    val bool: (String?, Boolean) -> Boolean = { value, fallback -> value?.toBooleanStrictOrNull() ?: fallback }
    val int: (String?, Int) -> Int = { value, fallback -> value?.toIntOrNull() ?: fallback }
    when (parts.first()) {
        "H" -> SprintDestination.Home(parts[1])
        "S" -> SprintDestination.Sites(parts[1])
        "Y" -> SprintDestination.History(parts[1])
        "HD" -> SprintDestination.HistoryDetail(decodeNavigationText(parts[2]), parts[1])
        "M" -> SprintDestination.Storage(parts[1])
        "T" -> SprintDestination.Settings(parts[1])
        "D" -> SprintDestination.Diagnostics(parts[1])
        "P" -> SprintDestination.Setup(parts[2].takeUnless { it == "-" }, parts[1])
        "IS" -> SprintDestination.ImportSetup(
            draftId = decodeNavigationText(parts[2]),
            videoPath = decodeNavigationText(parts[3]),
            siteId = parts.getOrNull(4)?.let(nullable),
            entryId = parts[1],
        )
        "F" -> SprintDestination.Confirm(decodeSite(parts[2]), parts[1])
        "C" -> SprintDestination.Capture(decodeSite(parts[2]), parts[1])
        "A" -> SprintDestination.Analysis(
            draftId = nullable(parts[2]),
            videoPath = nullable(parts[3]),
            recoveryDraftId = parts.getOrNull(4)?.let(nullable),
            errorMessage = parts.getOrNull(5)?.let(nullable),
            entryId = parts[1],
            siteId = parts.getOrNull(6)?.let(nullable),
        )
        "R" -> {
            val startUs = nullableLong(parts.getOrNull(4))
            val finishUs = nullableLong(parts.getOrNull(5))
            SprintDestination.Result(
                draftId = nullable(parts[2]),
                videoPath = nullable(parts.getOrNull(3) ?: "-"),
                startUs = startUs,
                finishUs = finishUs,
                reviewed = bool(parts.getOrNull(6), false),
                lowConfidence = bool(parts.getOrNull(7), false),
                candidateCount = int(parts.getOrNull(8), 1),
                suggestedStartUs = nullableLong(parts.getOrNull(9)) ?: startUs,
                suggestedFinishUs = nullableLong(parts.getOrNull(10)) ?: finishUs,
                trackId = nullableLong(parts.getOrNull(11)),
                siteId = parts.getOrNull(12)?.let(nullable),
                entryId = parts[1],
                frozenConfigJson = parts.getOrNull(13)?.let(nullable),
            )
        }
        "V" -> SprintDestination.Review(
            draftId = nullable(parts[2]),
            videoPath = nullable(parts[3]),
            startUs = nullableLong(parts.getOrNull(4)),
            finishUs = nullableLong(parts.getOrNull(5)),
            currentFrame = parts.getOrNull(6)?.toLongOrNull() ?: 0L,
            currentFrameUs = parts.getOrNull(7)?.toLongOrNull() ?: 0L,
            suggestedStartUs = nullableLong(parts.getOrNull(8)),
            suggestedFinishUs = nullableLong(parts.getOrNull(9)),
            lowConfidence = bool(parts.getOrNull(10), true),
            candidateCount = int(parts.getOrNull(11), 1),
            trackId = nullableLong(parts.getOrNull(12)),
            entryId = parts[1],
            frozenConfigJson = parts.getOrNull(13)?.let(nullable),
            reReviewRecordId = parts.getOrNull(14)?.let(nullable),
            reReviewStagedVideoPath = parts.getOrNull(15)?.let(nullable),
        )
        else -> null
    }
}.getOrNull()

private fun decodeSite(encoded: String): SiteTemplate =
    SiteTemplateCodec.decodeList(decodeNavigationText(encoded)).single()

private fun encodeNavigationText(value: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

private fun decodeNavigationText(value: String): String =
    String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)

@Composable
private fun CaptureDestinationContent(
    site: SiteTemplate,
    timing: TimingConfig,
    capabilities: List<CameraCapability>,
    entryId: String,
    draftStore: CaptureDraftStore,
    onFinished: (CaptureCompletion) -> Unit,
    onExit: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val initialPermission = remember {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            CameraPermissionState.Granted
        } else {
            CameraPermissionState.Denied
        }
    }
    val resolution = remember(site, capabilities) {
        val capability = if (site.cameraId.isBlank()) {
            capabilities.firstOrNull()
        } else {
            capabilities.firstOrNull { it.id == site.cameraId }
        }
        resolveCaptureConfig(
            capability = capability,
            requestedFps = site.fps,
            preferredSize = VideoSize(site.videoWidth, site.videoHeight),
        )
    }
    val captureConfig = resolution.config
    val pendingSidecar = remember(context) { PendingCaptureSidecar(File(context.filesDir, "captures")) }
    val pendingSnapshotJson = remember(site, timing, captureConfig) {
        captureConfig?.let { config ->
            pendingCaptureSnapshotJson(
                site = site,
                timing = timing,
                fps = config.fps,
                videoWidth = config.size.width,
                videoHeight = config.size.height,
                cameraId = config.cameraId,
            )
        }
    }
    val onCaptureOutputAllocated = remember(pendingSidecar, pendingSnapshotJson) {
        { output: File ->
            val json = requireNotNull(pendingSnapshotJson) { "本次冻结配置尚未就绪" }
            check(pendingSidecar.write(output, json)) { "无法写入 ${output.nameWithoutExtension}.json" }
        }
    }
    val initialStorage = remember(timing.windowSeconds, resolution) {
        assessStorage(
            availableBytes = context.filesDir.usableSpace,
            size = resolution.size,
            fps = resolution.actualFps ?: site.fps,
            windowSeconds = timing.windowSeconds,
        )
    }
    val vm = viewModel<CaptureViewModel>(key = "capture-$entryId") {
        CaptureViewModel(
            timing = timing,
            runUpMeters = site.runUpMeters,
            initialPermission = initialPermission,
            initialStorageSufficient = initialStorage.isSufficient,
            initialStorageMessage = initialStorage.message,
            fpsDegradationMessage = resolution.message,
            autoStartCountdown = false,
            draftSaver = draftStore,
        )
    }
    CaptureScreen(
        viewModel = vm,
        modifier = modifier,
        gates = site.gates,
        direction = site.direction,
        runUpMeters = site.runUpMeters,
        distanceMeters = site.distanceMeters,
        lensLabel = site.effectiveLensLabel,
        captureConfig = captureConfig,
        onSessionFinished = onFinished,
        onExit = onExit,
        onOpenDiagnostics = onOpenDiagnostics,
        onCaptureOutputAllocated = onCaptureOutputAllocated,
    )
}

@Composable
internal fun HomeScreen(
    selectedTemplate: SiteTemplate?,
    sprintRepo: SprintRepository,
    onStartTest: (SiteTemplate) -> Unit,
    onCreateSite: () -> Unit,
    onOpenSettings: () -> Unit,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
    onImportVideo: () -> Unit = {},
    importStatusMessage: String? = null,
    importInProgress: Boolean = false,
) {
    InfoPageShell(
        selectedTab = "home",
        onTab = onTab,
        modifier = modifier,
        bottomBar = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SprintPrimaryButton(
                    text = if (selectedTemplate == null) "创建场地并标定" else "开始测试",
                    onClick = {
                        val target = selectedTemplate
                        if (target == null) onCreateSite() else onStartTest(target)
                    },
                    modifier = Modifier.weight(1f).testTag("homePrimaryCta"),
                )
                SprintSecondaryButton(
                    text = if (importInProgress) "正在导入…" else "导入视频",
                    onClick = onImportVideo,
                    enabled = !importInProgress,
                    modifier = Modifier.weight(1f),
                    tag = "homeImportVideoButton",
                )
            }
            importStatusMessage?.let { message ->
                Text(
                    text = message,
                    color = SprintColors.Ink,
                    style = SprintType.Caption,
                    modifier = Modifier.testTag("homeImportStatus"),
                )
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("测速", color = SprintColors.Ink, style = SprintType.HeadingLg, modifier = Modifier.testTag("homeTitle"))
            SprintSecondaryButton(text = "设置", onClick = onOpenSettings, tag = "homeSettingsButton")
        }

        if (selectedTemplate == null) {
            SprintCardSurface {
                Text("还没有固定场地模板", color = SprintColors.Ink, style = SprintType.HeadingSm)
                Text(
                    "创建一次场地标定并保存参考构图与门线后，之后每次测速可直接从首页开始。",
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                )
            }
        } else {
            val protocol = selectedTemplate.protocolKey
            val bestState by produceState<HomePbQueryState?>(initialValue = null, protocol, selectedTemplate.id, sprintRepo) {
                value = null
                value = withContext(Dispatchers.IO) {
                    try {
                        val pbRecord = sprintRepo.best(protocol)
                        val latestRecord = sprintRepo.history(protocol).maxByOrNull { it.createdAtEpochMs }
                        HomePbQueryState(protocol = protocol, record = pbRecord, failed = false, latestRecord = latestRecord)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        HomePbQueryState(protocol = protocol, record = null, failed = true)
                    }
                }
            }
            SprintCardSurface {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("当前场地", color = SprintColors.InkMuted, style = SprintType.Caption)
                        Text(
                            "${selectedTemplate.name} · ${formatTimingNumber(selectedTemplate.distanceMeters)}m 分段",
                            color = SprintColors.Ink,
                            style = SprintType.HeadingSm,
                        )
                    }
                    SprintSecondaryButton(
                        text = "更换",
                        onClick = { onTab(SprintDestination.Sites()) },
                        tag = "homeChangeSiteButton",
                    )
                }
            }

            SprintCardSurface {
                val scopedState = bestState?.takeIf { it.protocol == protocol }
                HomePbSection(
                    state = scopedState,
                    distanceMeters = selectedTemplate.distanceMeters,
                )
                when {
                    scopedState == null -> Unit
                    scopedState.failed -> Text(
                        "上次测试与差值暂不可比较（查询异常）",
                        color = SprintColors.AccentOrange,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("homeLatestSummary"),
                    )
                    scopedState.latestRecord != null -> Text(
                        formatLatestHomeSummary(scopedState.latestRecord, scopedState.record),
                        color = SprintColors.Ink,
                        style = SprintType.BodyMedium,
                        modifier = Modifier.testTag("homeLatestSummary"),
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomePbSection(
    state: HomePbQueryState?,
    distanceMeters: Double,
) {
    if (state == null) {
        Text("PB 读取中…", color = SprintColors.InkMuted, style = SprintType.Caption, modifier = Modifier.testTag("homePbSummary"))
    } else if (state.failed) {
        Text("PB 查询异常，暂不可比较", color = SprintColors.AccentOrange, style = SprintType.Caption, modifier = Modifier.testTag("homePbSummary"))
    } else if (state.record != null && state.record.speedMps != null) {
        val pb = state.record
        val timeSec = if (pb.startUs != null && pb.finishUs != null && pb.finishUs > pb.startUs) {
            (pb.finishUs - pb.startUs) / 1_000_000.0
        } else {
            distanceMeters / pb.speedMps
        }
        val details = "耗时 ${String.format(Locale.US, "%.2f", timeSec)}s · ${formatFriendlyDateTime(pb.createdAtEpochMs)}"
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .testTag("homePbSummary"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("同条件最佳", color = SprintColors.InkMuted, style = SprintType.Caption)
            SprintMeasureText(
                value = String.format(Locale.US, "%.2f", pb.speedMps),
                unit = "m/s",
                color = SprintColors.TagSageInk,
                style = SprintType.StatLg,
                unitStyle = SprintType.DataNumber,
            )
            Text(
                text = details,
                color = SprintColors.InkMuted,
                style = SprintType.Caption,
                modifier = Modifier.testTag("homePbDetails"),
            )
        }
    } else {
        Text(
            "完成第一次有效测试后，在这里查看最佳成绩",
            color = SprintColors.InkMuted,
            style = SprintType.Caption,
            modifier = Modifier.testTag("homePbSummary"),
        )
    }
}

private data class HistoryDetailLoadState(
    val detail: com.sprint.ui.history.HistoryDetailData? = null,
    val error: String? = null,
    val notFound: Boolean = false,
)

private data class PendingDuplicateImport(
    val staged: StagedVideoImport,
    val existing: RecordEntity,
)

private suspend fun findNearestVideoFrame(videoPath: String?, targetUs: Long?): Pair<Long, Long> {
    if (videoPath.isNullOrBlank()) return 0L to (targetUs ?: 0L)
    return runCatching {
        nearestFrameToTimestamp(readVideoTimelineIndex(File(videoPath)), targetUs)
    }.getOrDefault(0L to (targetUs ?: 0L))
}

@Composable
private fun HistoryDestinationContent(
    service: HistoryQueryService,
    onOpenDetail: (String) -> Unit,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var trendProtocol by remember { mutableStateOf<ProtocolKey?>(null) }
    var periodDays by remember { mutableStateOf<Int?>(30) }
    var userTouchedPeriod by remember { mutableStateOf(false) }
    var revision by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val nowEpochMs = remember { System.currentTimeMillis() }

    val listResult by produceState<HistoryListResult?>(null, filter, revision, service) {
        value = null
        value = service.loadList(filter)
    }
    val availableProtocols = listResult?.protocols
    LaunchedEffect(availableProtocols, trendProtocol) {
        val resolved = resolveTrendProtocol(trendProtocol, availableProtocols)
        trendProtocol = resolved
        if (resolved != null && filter.protocol == null && filter.target == null && filter.runUpCm == null && filter.distanceMm == null) {
            filter = HistoryFilter(protocol = resolved)
        }
    }
    val trend by produceState<HistoryTrendResult?>(null, trendProtocol, revision, service) {
        value = null
        val protocol = trendProtocol
        if (protocol != null) value = service.loadTrend(protocol, TrendMetric.SPEED)
    }

    HistoryScreen(
        result = listResult,
        filter = filter,
        trend = trend,
        trendProtocol = trendProtocol,
        trendMetric = TrendMetric.SPEED,
        onFilterChange = { next ->
            filter = next
            next.protocol?.let { trendProtocol = it }
        },
        onTrendProtocolChange = { trendProtocol = it },
        onOpenDetail = onOpenDetail,
        onRetry = { revision++ },
        onTab = onTab,
        modifier = modifier,
        periodDays = resolveEffectivePeriodDays(periodDays, userTouchedPeriod, listResult?.records.orEmpty(), nowEpochMs),
        onPeriodChange = { days ->
            userTouchedPeriod = true
            periodDays = days
        },
        nowEpochMs = nowEpochMs,
    )
}

internal fun resolveTrendProtocol(current: ProtocolKey?, available: List<ProtocolKey>?): ProtocolKey? {
    if (available == null) return current
    return current?.takeIf { it in available } ?: available.firstOrNull()
}

private data class StorageDestinationLoad(
    val usage: StorageUsage?,
    val records: List<RecordEntity>,
    val orphans: List<OrphanCapture>,
    val error: String?,
)

@Composable
private fun StorageDestinationContent(
    sprintRepo: SprintRepository,
    videoStore: com.sprint.data.VideoStore,
    draftConfigStore: FileDraftMeasurementConfigStore,
    onOpenAnalysis: (SprintDestination.Analysis) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val capturesDir = remember(context) { File(context.filesDir, "captures") }
    val orphanRecovery = remember(capturesDir) { OrphanCaptureRecovery(capturesDir) }
    val orphanAdopter = remember(orphanRecovery, sprintRepo, videoStore, draftConfigStore) {
        OrphanCaptureAdopter(orphanRecovery, sprintRepo, videoStore, draftConfigStore)
    }
    var revision by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val load by produceState<StorageDestinationLoad?>(null, revision, sprintRepo, videoStore, orphanRecovery) {
        value = null
        value = try {
            withContext(Dispatchers.IO) {
                val manager = RecordVideoManager(sprintRepo, videoStore)
                StorageDestinationLoad(
                    usage = manager.usage(),
                    records = sprintRepo.allRecords(),
                    orphans = orphanRecovery.scan(),
                    error = null,
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            StorageDestinationLoad(
                usage = null,
                records = emptyList(),
                orphans = emptyList(),
                error = "存储或记录查询异常：${failure.message ?: failure.javaClass.simpleName}。未执行任何清理。",
            )
        }
    }

    StorageManagementScreen(
        usage = load?.usage,
        records = load?.records.orEmpty(),
        loading = load == null,
        errorMessage = load?.error,
        noticeMessage = notice,
        onBack = onBack,
        onRefresh = { revision++ },
        onBatchDeleteConfirmed = { selected ->
            scope.launch {
                val summary = withContext(Dispatchers.IO) {
                    RecordVideoManager(sprintRepo, videoStore).deleteConfirmedVideos(selected, confirmed = true)
                }
                notice = formatVideoDeleteSummary(summary)
                revision++
            }
        },
        onDeleteDraftConfirmed = { draftId ->
            scope.launch {
                val message = withContext(Dispatchers.IO) {
                    try {
                        val row = sprintRepo.byId(draftId)
                        if (row == null || row.status == RecordStatus.CONFIRMED) {
                            "草稿不存在或已是正式记录，未删除"
                        } else {
                            val outcome = ResultSaveController(sprintRepo).deleteDraft(draftId, row.videoUri, videoStore)
                            outcome.message ?: "已删除草稿记录" + (if (outcome.videoDeleted) "及受管目录内视频" else "（目录外或已不存在的视频未触碰）")
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        "删除草稿失败：${failure.message ?: failure.javaClass.simpleName}"
                    }
                }
                notice = message
                revision++
            }
        },
        onOpenDraft = { draft ->
            scope.launch {
                try {
                    val destination = withContext(Dispatchers.IO) {
                        analysisDestinationForDraft(draft, draftConfigStore)
                    }
                    onOpenAnalysis(destination)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    notice = "打开草稿失败：${failure.message ?: failure.javaClass.simpleName}。原视频与草稿均保留。"
                }
            }
        },
        orphanCaptures = load?.orphans.orEmpty(),
        onAdoptOrphan = { fileName ->
            scope.launch {
                try {
                    val adopted = withContext(Dispatchers.IO) {
                        orphanAdopter.adopt(fileName, UUID.randomUUID().toString())
                    }
                    revision++
                    onOpenAnalysis(
                        SprintDestination.Analysis(
                            draftId = adopted.draftId,
                            videoPath = adopted.videoPath,
                            recoveryDraftId = null,
                            errorMessage = null,
                            siteId = adopted.siteId,
                        ),
                    )
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    notice = failure.message ?: "恢复残留录像失败：${failure.javaClass.simpleName}"
                    revision++
                }
            }
        },
        onDeleteOrphan = { fileName ->
            scope.launch {
                val deleted = withContext(Dispatchers.IO) {
                    runCatching { orphanRecovery.delete(fileName) }.getOrDefault(false)
                }
                notice = if (deleted) {
                    "已删除残留录像 $fileName 及同名侧车"
                } else {
                    "删除未完整完成或文件仍在写入：$fileName。请刷新核对 MP4 与同名侧车；正式记录和其他草稿未被处理。"
                }
                revision++
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun GlobalSettingsScreen(
    settingsRepo: SettingsRepository,
    capabilities: List<CameraCapability>,
    onOpenDiagnostics: () -> Unit,
    onOpenStorage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val globalTimingState = produceState<TimingConfig?>(initialValue = null, settingsRepo) {
        settingsRepo.globalConfig.collect { value = it }
    }
    val global = globalTimingState.value
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.Canvas)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(SprintShapes.Sm)
                    .clickable(onClick = onBack)
                    .testTag("settingsBack"),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
            }
            Text("全局设置", color = SprintColors.Ink, style = SprintType.HeadingLg)
        }

        SprintCardSurface {
            Text("全局默认准备与录像时间", color = SprintColors.Ink, style = SprintType.HeadingSm)
            Text("场地模板可覆盖此处默认值；本次测试开始前还能临时覆盖，生效顺序为本次 > 场地 > 全局。", color = SprintColors.InkMuted, style = SprintType.Caption)
            if (global != null) {
                SprintNumberField(
                    value = global.prepSeconds.toString(),
                    onValueChange = { raw ->
                        raw.toIntOrNull()?.takeIf { it >= 5 }?.let {
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                settingsRepo.setGlobalConfig(TimingConfig(it, global.windowSeconds))
                            }
                        }
                    },
                    label = "全局默认准备倒计时（秒，≥5）",
                    tag = "settingsGlobalPrep",
                    unit = "秒",
                )
                SprintNumberField(
                    value = global.windowSeconds.toString(),
                    onValueChange = { raw ->
                        raw.toIntOrNull()?.takeIf { it >= 10 }?.let {
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                settingsRepo.setGlobalConfig(TimingConfig(global.prepSeconds, it))
                            }
                        }
                    },
                    label = "全局默认录像等待窗口（秒，≥10）",
                    tag = "settingsGlobalWindow",
                    unit = "秒",
                )
            }
        }

        SprintCardSurface {
            Text("存储与清理提示", color = SprintColors.Ink, style = SprintType.HeadingSm)
            Text(
                "内部存储可用空间：约 ${context.filesDir.usableSpace / (1024 * 1024)} MB。录像前会检查空间是否足够；空间不足时先清理，不会强行开录。",
                color = SprintColors.InkMuted,
                style = SprintType.DataNumber,
            )
            SprintSecondaryButton(text = "存储占用与批量清理", onClick = onOpenStorage, modifier = Modifier.fillMaxWidth().testTag("settingsOpenStorageButton"))
        }

        SprintCardSurface {
            Text("相机与高级诊断", color = SprintColors.Ink, style = SprintType.HeadingSm)
            Text("已枚举 ${capabilities.size} 个镜头。速度单位默认 m/s。", color = SprintColors.InkMuted, style = SprintType.Caption)
            SprintSecondaryButton(text = "查看 Camera2 镜头与帧率诊断", onClick = onOpenDiagnostics, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun InfoPageShell(
    selectedTab: String,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxSize().background(SprintColors.Canvas)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        if (bottomBar != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SprintColors.Surface)
                    .drawBehind {
                        drawLine(SprintColors.HairlineSoft, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = bottomBar,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(SprintColors.Surface)
                .drawBehind {
                    drawLine(SprintColors.HairlineSoft, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                },
        ) {
            val tabs = listOf(
                Triple("home", "测速", SprintDestination.Home()),
                Triple("history", "记录", SprintDestination.History()),
                Triple("sites", "场地", SprintDestination.Sites()),
            )
            tabs.forEach { (key, label, dest) ->
                val selected = selectedTab == key
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (selected) SprintColors.TintMint else Color.Transparent)
                        .clickable { if (!selected) onTab(dest) }
                        .testTag("navTab_$key"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (selected) SprintColors.TagSageInk else SprintColors.InkMuted,
                        style = SprintType.Button.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen(text: String = "正在读取场地与时间配置…") {
    Box(
        modifier = Modifier.fillMaxSize().background(SprintColors.Canvas),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = SprintColors.InkMuted, style = SprintType.Body)
    }
}

internal data class HomePbQueryState(
    val protocol: ProtocolKey,
    val record: RecordEntity?,
    val failed: Boolean,
    val latestRecord: RecordEntity? = null,
)
