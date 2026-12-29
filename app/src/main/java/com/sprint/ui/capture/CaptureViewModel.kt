package com.sprint.ui.capture

import android.content.Context
import androidx.lifecycle.ViewModel
import com.sprint.camera.CaptureConfig
import com.sprint.camera.RecordedVideo
import com.sprint.core.measurement.TimingConfig
import com.sprint.core.session.RecordingSession
import com.sprint.core.session.SessionEvent
import com.sprint.core.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class CameraPermissionState { Granted, Denied, Unknown }

enum class CapturePhase { Idle, Preparing, Recording, ReadyToAnalyze, Cancelled, Blocked }

enum class CaptureFinishReason { ManualStop, WindowTimeout, Interrupted }

data class SavedCaptureDraft(
    val draftId: String,
    val videoPath: String,
    val status: String,
)

class CaptureDraftSaveException(
    val draftId: String,
    val videoPath: String,
    cause: Throwable,
) : Exception("视频已保存，但草稿数据库更新失败", cause)

fun interface CaptureDraftSaver {
    suspend fun save(video: RecordedVideo, reason: CaptureFinishReason): SavedCaptureDraft
}

data class CaptureCompletion(
    val reason: CaptureFinishReason,
    val video: RecordedVideo?,
    val draftId: String? = null,
    val recoveryDraftId: String? = null,
    val videoPath: String? = null,
    val errorMessage: String? = null,
)

interface CaptureSessionListener {
    fun onRecordingStartRequested(): Boolean
    fun onRecordingStopRequested(reason: CaptureFinishReason)
    fun onCancelRequested() {}
}

data class CaptureUiState(
    val phase: CapturePhase,
    val prepSecondsLeft: Int,
    val elapsedRecordingSeconds: Int,
    val windowRemainingSeconds: Int,
    val windowTotalSeconds: Int,
    val voiceCue: String?,
    val voicePromptStatus: String,
    val statusMessage: String,
    val personCrossingCount: Int = 0,
    val cameraPermission: CameraPermissionState,
    val storageSufficient: Boolean,
    val storageMessage: String?,
    val fpsDegradationMessage: String?,
    val lastFinishReason: CaptureFinishReason? = null,
    val completion: CaptureCompletion? = null,
)

class CaptureViewModel(
    private val prepSeconds: Int,
    private val windowSeconds: Int,
    private val runUpMeters: Double = 30.0,
    private val listener: CaptureSessionListener? = null,
    initialPermission: CameraPermissionState = CameraPermissionState.Granted,
    initialStorageSufficient: Boolean = true,
    initialStorageMessage: String? = null,
    private val fpsDegradationMessage: String? = null,
    private val testPreviewMode: Boolean = false,
    private val autoStartCountdown: Boolean = true,
    private val draftSaver: CaptureDraftSaver? = null,
    private val persistenceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : ViewModel() {
    constructor(
        timing: TimingConfig,
        runUpMeters: Double = 30.0,
        listener: CaptureSessionListener? = null,
        initialPermission: CameraPermissionState = CameraPermissionState.Granted,
        initialStorageSufficient: Boolean = true,
        initialStorageMessage: String? = null,
        fpsDegradationMessage: String? = null,
        testPreviewMode: Boolean = false,
        autoStartCountdown: Boolean = true,
        draftSaver: CaptureDraftSaver? = null,
        persistenceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        prepSeconds = timing.prepSeconds,
        windowSeconds = timing.windowSeconds,
        runUpMeters = runUpMeters,
        listener = listener,
        initialPermission = initialPermission,
        initialStorageSufficient = initialStorageSufficient,
        initialStorageMessage = initialStorageMessage,
        fpsDegradationMessage = fpsDegradationMessage,
        testPreviewMode = testPreviewMode,
        autoStartCountdown = autoStartCountdown,
        draftSaver = draftSaver,
        persistenceScope = persistenceScope,
    )

    private var session = RecordingSession(prepSeconds)
    private var listenerRef: CaptureSessionListener? = listener
    private var recordingBridge: CaptureRecordingBridge? = null
    private val completionStarted = AtomicBoolean(false)

    val initialPrepSeconds: Int get() = prepSeconds
    val initialWindowSeconds: Int get() = windowSeconds

    fun attachListener(listener: CaptureSessionListener?) {
        listenerRef = listener
    }

    internal fun getOrCreateBridge(context: Context, config: CaptureConfig): CaptureRecordingBridge {
        recordingBridge?.let { existing ->
            if (existing.config == config) return existing
            existing.closeOnExit()
        }
        return CaptureRecordingBridge(
            context = context.applicationContext,
            config = config,
            onStopResult = ::onRecordingStopped,
        ).also { recordingBridge = it }
    }

    fun closeBridgeOnExit() {
        interruptRecording()
        recordingBridge?.closeOnExit()
    }

    private val _sessionState = MutableStateFlow<SessionState>(session.state)
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private val _uiState = MutableStateFlow(
        CaptureUiState(
            phase = if (autoStartCountdown) CapturePhase.Preparing else CapturePhase.Idle,
            prepSecondsLeft = prepSeconds,
            elapsedRecordingSeconds = 0,
            windowRemainingSeconds = windowSeconds,
            windowTotalSeconds = windowSeconds,
            voiceCue = null,
            voicePromptStatus = "最后 10 秒将播报剩余秒数",
            statusMessage = if (autoStartCountdown) {
                "准备中：请前往 ${formatDistance(runUpMeters)} 米助跑起点，到达后先观察跑道"
            } else {
                "就绪：确认门线对准跑道后点击右侧红钮开始拍摄"
            },
            cameraPermission = initialPermission,
            storageSufficient = initialStorageSufficient,
            storageMessage = initialStorageMessage,
            fpsDegradationMessage = fpsDegradationMessage,
        ),
    )
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    fun tick() {
        when (val state = _sessionState.value) {
            is SessionState.Preparing -> {
                if (state.secondsLeft <= 0 || _uiState.value.phase != CapturePhase.Preparing) return
                val next = session.dispatch(SessionEvent.Tick)
                _sessionState.value = next
                val left = (next as SessionState.Preparing).secondsLeft
                if (left == 0) {
                    attemptRecordingStart()
                } else {
                    val cue = if (left in 1..10) left.toString() else null
                    _uiState.update { current ->
                        current.copy(
                            prepSecondsLeft = left,
                            voiceCue = cue,
                            voicePromptStatus = if (cue != null) "语音提示：准备剩余 $left 秒" else "最后 10 秒将播报剩余秒数",
                        )
                    }
                }
            }
            SessionState.Recording -> {
                val elapsed = _uiState.value.elapsedRecordingSeconds + 1
                val remaining = (windowSeconds - elapsed).coerceAtLeast(0)
                if (remaining == 0) {
                    finishRecording(CaptureFinishReason.WindowTimeout)
                } else {
                    _uiState.update { current ->
                        current.copy(
                            elapsedRecordingSeconds = elapsed,
                            windowRemainingSeconds = remaining,
                        )
                    }
                }
            }
            else -> Unit
        }
    }

    private fun attemptRecordingStart() {
        val current = _uiState.value
        when {
            current.cameraPermission != CameraPermissionState.Granted -> {
                _uiState.update { latest ->
                    latest.copy(
                        phase = CapturePhase.Blocked,
                        prepSecondsLeft = 0,
                        statusMessage = "相机权限被拒绝，无法开始录像。请重新授权相机权限后再试。",
                    )
                }
                return
            }
            !current.storageSufficient -> {
                _uiState.update { latest ->
                    latest.copy(
                        phase = CapturePhase.Blocked,
                        prepSecondsLeft = 0,
                        statusMessage = latest.storageMessage ?: "存储空间不足，请先清理旧视频后再录像。",
                    )
                }
                return
            }
        }
        val backend = listenerRef
        if (backend == null && !testPreviewMode) {
            _uiState.update { latest ->
                latest.copy(
                    phase = CapturePhase.Blocked,
                    prepSecondsLeft = 0,
                    statusMessage = "未连接相机录像后端，无法开始录像。请检查镜头能力后重试。",
                )
            }
            return
        }
        val started = backend?.onRecordingStartRequested() ?: true
        if (!started) {
            _uiState.update { latest ->
                latest.copy(
                    phase = CapturePhase.Blocked,
                    prepSecondsLeft = 0,
                    statusMessage = "相机录像未能启动，未生成任何视频。请检查预览连接、镜头与帧率设置后重试。",
                )
            }
            return
        }
        _sessionState.value = session.dispatch(SessionEvent.CountdownFinished)
        _uiState.update { latest ->
            latest.copy(
                phase = CapturePhase.Recording,
                prepSecondsLeft = 0,
                elapsedRecordingSeconds = 0,
                windowRemainingSeconds = windowSeconds,
                voiceCue = "录像已开始",
                voicePromptStatus = "提示：录像已开始，确认跑道安全后起跑",
                statusMessage = "录像中，确认跑道安全后起跑（到达助跑起点后安全起跑）",
            )
        }
    }

    fun onPersonCrossed(): Boolean {
        if (_sessionState.value != SessionState.Recording) return false
        _sessionState.value = session.dispatch(SessionEvent.PersonCrossed)
        _uiState.update { current ->
            val count = current.personCrossingCount + 1
            current.copy(
                personCrossingCount = count,
                statusMessage = "检测到人员经过：录像继续，不提前停止（本次窗口已记录 $count 次经过）",
            )
        }
        return true
    }

    fun stopManually() {
        if (_sessionState.value == SessionState.Recording) {
            finishRecording(CaptureFinishReason.ManualStop)
        }
    }

    fun onShutterClick() {
        when (_uiState.value.phase) {
            CapturePhase.Recording -> stopManually()
            CapturePhase.Idle, CapturePhase.Blocked, CapturePhase.Cancelled -> startManualPreparation()
            CapturePhase.Preparing, CapturePhase.ReadyToAnalyze -> Unit
        }
    }

    private fun startManualPreparation() {
        completionStarted.set(false)
        session = RecordingSession(prepSeconds)
        _sessionState.value = session.state
        _uiState.update { current ->
            current.copy(
                phase = CapturePhase.Preparing,
                prepSecondsLeft = prepSeconds,
                elapsedRecordingSeconds = 0,
                windowRemainingSeconds = windowSeconds,
                voiceCue = null,
                voicePromptStatus = "最后 10 秒将播报剩余秒数",
                lastFinishReason = null,
                completion = null,
                statusMessage = "准备倒计时：前往 ${formatDistance(runUpMeters)} 米助跑起点，倒计时结束自动开拍",
            )
        }
    }

    fun interruptRecording() {
        if (_sessionState.value == SessionState.Recording) {
            finishRecording(CaptureFinishReason.Interrupted)
        }
    }

    fun onRecordingStopped(
        reason: CaptureFinishReason,
        video: RecordedVideo?,
        errorMessage: String?,
    ) {
        if (completionStarted.getAndSet(true)) return
        val saver = draftSaver
        if (video == null || saver == null) {
            _uiState.update { current ->
                current.copy(
                    completion = CaptureCompletion(
                        reason = reason,
                        video = video,
                        videoPath = video?.file?.absolutePath,
                        errorMessage = errorMessage,
                    ),
                )
            }
            return
        }
        persistenceScope.launch {
            val completion = runCatching { saver.save(video, reason) }.fold(
                onSuccess = { saved ->
                    CaptureCompletion(
                        reason = reason,
                        video = video.copy(file = File(saved.videoPath)),
                        draftId = saved.draftId,
                        videoPath = saved.videoPath,
                        errorMessage = errorMessage,
                    )
                },
                onFailure = { failure ->
                    val recovery = failure as? CaptureDraftSaveException
                    CaptureCompletion(
                        reason = reason,
                        video = if (recovery == null) video else video.copy(file = File(recovery.videoPath)),
                        recoveryDraftId = recovery?.draftId,
                        videoPath = recovery?.videoPath ?: video.file.absolutePath,
                        errorMessage = "草稿保存失败：${failure.message ?: failure.javaClass.simpleName}",
                    )
                },
            )
            _uiState.update { current -> current.copy(completion = completion) }
        }
    }

    fun cancel() {
        when (_sessionState.value) {
            is SessionState.Preparing -> {
                _sessionState.value = session.dispatch(SessionEvent.Cancel)
                listenerRef?.onCancelRequested()
                _uiState.update { current ->
                    current.copy(
                        phase = CapturePhase.Cancelled,
                        statusMessage = "已取消本次准备，未开始录像",
                    )
                }
            }
            SessionState.Recording -> interruptRecording()
            else -> Unit
        }
    }

    fun updatePermission(state: CameraPermissionState) {
        _uiState.update { current -> current.copy(cameraPermission = state) }
    }

    fun updateStorage(sufficient: Boolean, message: String?) {
        _uiState.update { current ->
            current.copy(storageSufficient = sufficient, storageMessage = message)
        }
    }

    fun retryPreparation() {
        completionStarted.set(false)
        session = RecordingSession(prepSeconds)
        _sessionState.value = session.state
        _uiState.update { current ->
            current.copy(
                phase = CapturePhase.Preparing,
                prepSecondsLeft = prepSeconds,
                elapsedRecordingSeconds = 0,
                windowRemainingSeconds = windowSeconds,
                voiceCue = null,
                lastFinishReason = null,
                completion = null,
                statusMessage = "重新准备：请前往 ${formatDistance(runUpMeters)} 米助跑起点",
            )
        }
    }

    private fun finishRecording(reason: CaptureFinishReason) {
        if (_sessionState.value != SessionState.Recording) return
        val event = when (reason) {
            CaptureFinishReason.ManualStop, CaptureFinishReason.Interrupted -> SessionEvent.UserStopped
            CaptureFinishReason.WindowTimeout -> SessionEvent.WindowFinished
        }
        _sessionState.value = session.dispatch(event)
        _uiState.update { current ->
            current.copy(
                phase = CapturePhase.ReadyToAnalyze,
                lastFinishReason = reason,
                windowRemainingSeconds = if (reason == CaptureFinishReason.WindowTimeout) 0 else current.windowRemainingSeconds,
                statusMessage = when (reason) {
                    CaptureFinishReason.WindowTimeout ->
                        "录像窗口已结束：视频保留为未完成草稿（窗口超时未识别成绩），进入待分析队列"
                    CaptureFinishReason.Interrupted ->
                        "本次录像已中断：正在完成视频并保存可恢复的未完成草稿"
                    CaptureFinishReason.ManualStop ->
                        "已手动停止录像：原视频保留并进入本地分析草稿，尚未生成识别成绩"
                },
            )
        }
        listenerRef?.onRecordingStopRequested(reason)
    }

    override fun onCleared() {
        closeBridgeOnExit()
        super.onCleared()
    }

    private fun formatDistance(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
}
