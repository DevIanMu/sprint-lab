package com.sprint.ui.capture

import android.content.Context
import android.view.Surface
import android.view.SurfaceView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sprint.camera.CaptureConfig
import com.sprint.camera.RecordedVideo
import com.sprint.camera.SprintCameraController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal class RecordingStartRecovery(
    private val closeController: () -> Unit,
    private val prepare: () -> Unit,
) {
    fun start(block: () -> Unit): Result<Unit> = runCatching(block).onFailure {
        closeController()
        prepare()
    }
}

internal class CaptureRecordingBridge(
    private val context: Context,
    val config: CaptureConfig,
    private val onStopResult: (CaptureFinishReason, RecordedVideo?, String?) -> Unit,
    private var onCaptureOutputAllocated: (outputFile: File) -> Unit = {},
) : CaptureSessionListener {
    var status by mutableStateOf("等待预览 Surface")
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stopScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startRecovery = RecordingStartRecovery(::closeController, ::prepareIfReady)
    private var permissionGranted = false
    private var surface: Surface? = null
    private var attachedSurface: Surface? = null
    private var controller: SprintCameraController? = null
    private var prepareJob: Job? = null
    private var prepared = false
    private var recording = false
    private var stopDispatched = false
    private var outputFile: File? = null
    private var sidecarNotifiedOutput: File? = null

    fun setOnCaptureOutputAllocated(callback: (outputFile: File) -> Unit) {
        onCaptureOutputAllocated = callback
    }

    private fun notifyCaptureOutputAllocated(output: File) {
        if (sidecarNotifiedOutput == output) return
        sidecarNotifiedOutput = output
        runCatching { onCaptureOutputAllocated(output) }.onFailure { failure ->
            errorMessage = "录像配置侧车写入失败：${failure.message ?: failure.javaClass.simpleName}。若进程中断，视频会保留，但缺少可恢复配置。"
        }
    }

    fun onSurfaceReady(surface: Surface, view: SurfaceView) {
        this.surface = surface.takeIf { it.isValid }
        if (this.surface == null) {
            attachedSurface = null
            if (!recording) closeController()
        }
        prepareIfReady()
    }

    fun onPermissionChanged(granted: Boolean) {
        permissionGranted = granted
        if (granted) {
            prepareIfReady()
        } else if (!recording) {
            closeController()
            status = "相机权限未授予，无法打开实时预览或录像"
        }
    }

    fun onSurfaceDestroyed() {
        surface = null
        attachedSurface = null
        if (recording) {
            status = "预览 Surface 正在重建，录像继续"
        } else if (!stopDispatched) {
            closeController()
            status = "预览 Surface 已销毁，等待重建"
        }
    }

    fun prepareIfReady() {
        if (!permissionGranted) {
            status = "相机权限未授予，无法打开实时预览或录像"
            return
        }
        if (config.cameraId.isBlank()) {
            status = "未选择可用镜头，无法录像"
            return
        }
        val currentSurface = surface
        if (currentSurface == null || !currentSurface.isValid) {
            status = "等待预览 Surface 就绪"
            return
        }
        val existing = controller
        if (prepared && existing != null && !existing.isClosed) {
            if (attachedSurface !== currentSurface && prepareJob?.isActive != true) {
                reconnectPreview(existing, currentSurface)
            }
            return
        }
        closeController()

        val c = SprintCameraController(context)
        controller = c
        val dir = File(context.filesDir, "captures").apply { mkdirs() }
        val out = File(dir, "capture_${UUID.randomUUID()}.mp4")
        outputFile = out
        notifyCaptureOutputAllocated(out)
        status = "正在配置 Camera2 录像会话（${config.size.width}×${config.size.height} @ ${config.fps} fps）…"
        prepareJob = scope.launch {
            try {
                c.prepare(config, currentSurface, out)
                c.startPreview()
                if (controller === c) {
                    prepared = true
                    attachedSurface = currentSurface
                    status = "Camera2 实时预览已就绪，倒计时结束后自动开始录像"
                }
            } catch (cancelled: CancellationException) {
                runCatching { c.close() }
                throw cancelled
            } catch (failure: Throwable) {
                runCatching { c.close() }
                if (controller === c) {
                    controller = null
                    prepared = false
                    errorMessage = "相机准备失败：${failure.message ?: failure.javaClass.simpleName}。请返回检查镜头或权限。"
                    status = "相机未就绪"
                }
            }
        }
    }

    private fun reconnectPreview(c: SprintCameraController, preview: Surface) {
        status = "正在重新连接 Camera2 预览，录像继续"
        prepareJob = scope.launch {
            try {
                c.updatePreview(preview)
                if (controller === c) {
                    attachedSurface = preview
                    status = if (recording) "预览已恢复，录像继续" else "Camera2 实时预览已恢复"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (controller === c) {
                    errorMessage = "预览恢复失败：${failure.message ?: failure.javaClass.simpleName}"
                    if (recording) stopAndFinalize(CaptureFinishReason.Interrupted)
                }
            }
        }
    }

    override fun onRecordingStartRequested(): Boolean {
        val c = controller
        if (!prepared || c == null || c.isClosed || surface?.isValid != true) {
            status = "相机尚未准备就绪，未启动录像"
            return false
        }
        return startRecovery.start { c.startRecording() }.fold(
            onSuccess = {
                recording = true
                stopDispatched = false
                status = "正在写入录像文件"
                true
            },
            onFailure = { failure ->
                recording = false
                prepared = false
                errorMessage = "录像启动失败：${failure.message ?: "MediaRecorder 启动异常"}；正在重新准备相机"
                false
            },
        )
    }

    override fun onRecordingStopRequested(reason: CaptureFinishReason) {
        stopAndFinalize(reason)
    }

    override fun onCancelRequested() {
        closeOnExit()
    }

    fun closeOnExit() {
        when {
            recording -> stopAndFinalize(CaptureFinishReason.Interrupted)
            !stopDispatched -> closeController()
        }
    }

    private fun stopAndFinalize(reason: CaptureFinishReason) {
        val c = controller ?: return
        if (!recording || stopDispatched) return
        recording = false
        stopDispatched = true
        val output = outputFile
        stopScope.launch {
            val result = runCatching { c.stopRecording() }
            runCatching { c.close() }
            withContext(Dispatchers.Main) {
                if (controller === c) controller = null
                prepared = false
                val error = result.exceptionOrNull()
                val recoveredPartial = if (error != null && output?.isFile == true && output.length() > 0L) {
                    RecordedVideo(output, config.size.width, config.size.height, config.fps)
                } else {
                    null
                }
                val video = result.getOrNull() ?: recoveredPartial
                val resultReason = if (error == null) reason else CaptureFinishReason.Interrupted
                if (error != null) {
                    errorMessage = "录像停止异常：${error.message}（非空视频仍将保存为未完成草稿）"
                }
                status = if (video != null) "录像已完成，正在保存草稿：${video.file.absolutePath}" else "录像文件未能完成"
                onStopResult(
                    resultReason,
                    video,
                    if (video != null) error?.message else (error?.message ?: "录像文件为空"),
                )
            }
        }
    }

    private fun closeController() {
        prepareJob?.cancel()
        prepareJob = null
        prepared = false
        recording = false
        stopDispatched = false
        attachedSurface = null
        runCatching { controller?.close() }
        controller = null
        outputFile?.let { file -> if (file.isFile && file.length() == 0L) runCatching { file.delete() } }
        outputFile = null
    }
}
