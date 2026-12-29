package com.sprint.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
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
import com.sprint.core.measurement.TimingConfig
import com.sprint.analysis.decodeVideoTimelineTimestamps
import com.sprint.data.CaptureDraftStore
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.DraftMeasurementConfigStore
import com.sprint.data.FileDraftMeasurementConfigStore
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
import com.sprint.data.formatVideoDeleteDetailNotice
import com.sprint.data.formatVideoDeleteSummary
import com.sprint.data.SiteTemplate
import com.sprint.data.SiteTemplateCodec
import com.sprint.data.SprintRepository
import com.sprint.ui.capture.CameraPermissionState
import com.sprint.ui.capture.CaptureCompletion
import com.sprint.ui.capture.CaptureScreen
import com.sprint.ui.capture.CaptureViewModel
import com.sprint.ui.components.ProtocolNoteBox
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintNumberField
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.analysis.AnalysisDestination
import com.sprint.ui.analysis.DraftAnalysisSessionCache
import com.sprint.ui.analysis.SelectionDestination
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
import com.sprint.ui.review.ReviewDestination
import com.sprint.ui.review.ReviewPolicy
import com.sprint.ui.review.ReviewViewModel
import com.sprint.ui.settings.CameraDiagnosticsScreen
import com.sprint.ui.settings.StorageManagementScreen
import com.sprint.ui.setup.SiteLibraryScreen
import com.sprint.ui.setup.SiteSetupScreen
import com.sprint.ui.setup.SiteSetupViewModel
import com.sprint.ui.setup.TemplateConfirmScreen
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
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

    when (val dest = current) {
        is SprintDestination.Home -> HomeScreen(
            templates = templates,
            selectedTemplate = selectedTemplate,
            sprintRepo = sprintRepo,
            capabilities = capabilities,
            onStartTest = { site -> navigate(SprintDestination.Confirm(site)) },
            onCreateSite = { navigate(SprintDestination.Setup()) },
            onEditSite = { site -> navigate(SprintDestination.Setup(site.id)) },
            onSelectSite = { site -> coroutineScope.launch { settingsRepo.setSelectedSiteId(site.id) } },
            onOpenSettings = { navigate(SprintDestination.Settings()) },
            onOpenDiagnostics = { navigate(SprintDestination.Diagnostics()) },
            onTab = { tab -> switchTab(tab) },
            modifier = modifier,
        )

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
                                    initiallyReviewed = false,
                                    savedStateHandle = extras.createSavedStateHandle(),
                                ) as T
                            }
                        },
                    )
                    val loadTimeline: suspend () -> List<FrameTime> = remember(videoPath, timeline) {
                        {
                            when {
                                timeline.isNotEmpty() -> timeline
                                else -> decodeVideoTimelineTimestamps(videoPath)
                            }
                        }
                    }

                    ReviewDestination(
                        viewModel = vm,
                        gates = resolved.gates,
                        videoPath = videoPath,
                        hipSamples = hipSamples,
                        lowConfidence = dest.lowConfidence,
                        gatesVerified = resolved.gatesVerified,
                        distanceMeters = resolved.distanceM,
                        onLoadTimeline = loadTimeline,
                        onConfirm = { confirmedStart, confirmedFinish ->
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
                        },
                        onBack = { if (backStack.size > 1) popBack() else goHome() },
                        modifier = modifier,
                    )
                }
            }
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
private fun HomeScreen(
    templates: List<SiteTemplate>,
    selectedTemplate: SiteTemplate?,
    sprintRepo: SprintRepository,
    capabilities: List<CameraCapability>,
    onStartTest: (SiteTemplate) -> Unit,
    onCreateSite: () -> Unit,
    onEditSite: (SiteTemplate) -> Unit,
    onSelectSite: (SiteTemplate) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    InfoPageShell(selectedTab = "home", onTab = onTab, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SprintLab", color = SprintColors.Ink, style = SprintType.HeadingMd)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SprintSecondaryButton(text = "诊断", onClick = onOpenDiagnostics, tag = "homeDiagnosticsButton")
                SprintSecondaryButton(text = "设置", onClick = onOpenSettings, tag = "homeSettingsButton")
            }
        }

        Text("测速首页", color = SprintColors.Ink, style = SprintType.HeadingLg, modifier = Modifier.testTag("homeTitle"))
        Text("行进间分段测速 · 本地离线测量，证据可追溯", color = SprintColors.InkMuted, style = SprintType.Caption)

        if (selectedTemplate == null) {
            SprintCardSurface {
                Text("还没有固定场地模板", color = SprintColors.Ink, style = SprintType.HeadingSm)
                Text(
                    "创建一次场地标定并保存参考构图与门线后，之后每次测速从首页到录像只需“开始测试”和“确认并开始准备”两步。",
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                )
                SprintPrimaryButton(
                    text = "创建场地并标定",
                    onClick = onCreateSite,
                    modifier = Modifier.fillMaxWidth().testTag("homePrimaryCta"),
                )
            }
        } else {
            val protocol = selectedTemplate.protocolKey
            val bestState by produceState<HomePbQueryState?>(initialValue = null, protocol, selectedTemplate.id) {
                value = withContext(Dispatchers.IO) {
                    val result = runCatching { sprintRepo.best(protocol) }
                    HomePbQueryState(record = result.getOrNull(), failed = result.isFailure)
                }
            }
            SprintCardSurface {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SprintBadge(
                        text = if (selectedTemplate.target.name == "MaxSpeed") "最高速度分段" else "普通行进间分段",
                        background = SprintColors.TagSage,
                        contentColor = SprintColors.TagSageInk,
                    )
                    Text("当前场地", color = SprintColors.InkMuted, style = SprintType.Caption)
                }
                Text(selectedTemplate.name, color = SprintColors.Ink, style = SprintType.HeadingSm)
                Text(
                    "助跑 ${formatTimingNumber(selectedTemplate.runUpMeters)} m · 分段 ${formatTimingNumber(selectedTemplate.distanceMeters)} m · 减速余量 ${formatTimingNumber(selectedTemplate.decelMeters)} m",
                    color = SprintColors.Ink,
                    style = SprintType.DataNumber,
                )
                Text(
                    "${selectedTemplate.effectiveLensLabel} · ${selectedTemplate.videoWidth}×${selectedTemplate.videoHeight} @ ${selectedTemplate.fps} fps · 准备 ${selectedTemplate.prepSeconds} s / 窗口 ${selectedTemplate.windowSeconds} s",
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                )
                val pbState = bestState
                if (pbState == null) {
                    Text("PB 读取中…", color = SprintColors.InkMuted, style = SprintType.Caption, modifier = Modifier.testTag("homePbSummary"))
                } else if (pbState.failed) {
                    Text("PB 查询异常，暂不可比较", color = SprintColors.AccentOrange, style = SprintType.Caption, modifier = Modifier.testTag("homePbSummary"))
                } else if (pbState.record != null && pbState.record.speedMps != null) {
                    val pb = pbState.record
                    val timeSec = selectedTemplate.distanceMeters / pb.speedMps
                    Text(
                        "同协议 PB：${String.format(Locale.US, "%.3f", timeSec)} s · ${String.format(Locale.US, "%.2f", pb.speedMps)} m/s",
                        color = SprintColors.TagSageInk,
                        style = SprintType.Stat,
                        modifier = Modifier.testTag("homePbSummary"),
                    )
                } else {
                    Text(
                        "最近成绩 / PB：暂无已确认正式成绩（跑后分析确认才写入）",
                        color = SprintColors.InkMuted,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("homePbSummary"),
                    )
                }
                SprintPrimaryButton(
                    text = "开始测试",
                    onClick = { onStartTest(selectedTemplate) },
                    modifier = Modifier.fillMaxWidth().testTag("homePrimaryCta"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SprintSecondaryButton(
                        text = "编辑/重新标定",
                        onClick = { onEditSite(selectedTemplate) },
                        tag = "homeEditSiteButton",
                        modifier = Modifier.weight(1f),
                    )
                    SprintSecondaryButton(
                        text = "新建场地",
                        onClick = onCreateSite,
                        tag = "homeNewSiteButton",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (templates.size > 1) {
                Text("切换其他已保存场地：", color = SprintColors.InkMuted, style = SprintType.Caption)
                templates.filterNot { it.id == selectedTemplate.id }.forEach { other ->
                    SprintSecondaryButton(
                        text = "切换到「${other.name}」",
                        onClick = { onSelectSite(other) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        ProtocolNoteBox(
            text = "协议提示：髋部通过起点门为 T=0。最高速度分段默认 30 米助跑与 20 米减速余量，不同助跑距离的成绩分开比较。",
        )
        Text(
            if (capabilities.isEmpty()) {
                "相机状态：尚未探测到可用 Camera2 镜头（模拟器/无设备环境或权限受限），可在诊断页查看。"
            } else {
                "已探测 ${capabilities.size} 个 Camera2 逻辑/物理镜头；实际可用帧率以配置锁定结果为准。"
            },
            color = SprintColors.InkMuted,
            style = SprintType.Caption,
        )
    }
}

private data class HistoryDetailLoadState(
    val detail: com.sprint.ui.history.HistoryDetailData? = null,
    val error: String? = null,
    val notFound: Boolean = false,
)

@Composable
private fun HistoryDestinationContent(
    service: HistoryQueryService,
    onOpenDetail: (String) -> Unit,
    onTab: (SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var trendProtocol by remember { mutableStateOf<com.sprint.core.measurement.ProtocolKey?>(null) }
    var trendMetric by remember { mutableStateOf(TrendMetric.TIME) }
    var revision by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    val listResult by produceState<HistoryListResult?>(null, filter, revision, service) {
        value = null
        value = service.loadList(filter)
    }
    val protocols = listResult?.protocols.orEmpty()
    LaunchedEffect(protocols, trendProtocol) {
        val currentProtocol = trendProtocol
        if (currentProtocol == null || protocols.none { it == currentProtocol }) {
            trendProtocol = protocols.firstOrNull()
        }
    }
    val trend by produceState<HistoryTrendResult?>(null, trendProtocol, trendMetric, revision, service) {
        value = null
        val protocol = trendProtocol
        if (protocol != null) value = service.loadTrend(protocol, trendMetric)
    }

    HistoryScreen(
        result = listResult,
        filter = filter,
        trend = trend,
        trendProtocol = trendProtocol,
        trendMetric = trendMetric,
        onFilterChange = { filter = it },
        onTrendProtocolChange = { trendProtocol = it },
        onTrendMetricChange = { trendMetric = it },
        onOpenDetail = onOpenDetail,
        onRetry = { revision++ },
        onTab = onTab,
        modifier = modifier,
    )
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

private data class HomePbQueryState(val record: RecordEntity?, val failed: Boolean)
