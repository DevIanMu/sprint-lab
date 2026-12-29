package com.sprint.camera

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File

data class CaptureConfig(
    val cameraId: String,
    val size: VideoSize,
    val fps: Int,
    val stabilization: Boolean,
)

data class RecordedVideo(
    val file: File,
    val width: Int,
    val height: Int,
    val frameRate: Int,
)

class SprintCameraController internal constructor(
    private val cameraManager: CameraManager?,
    private val capabilities: List<CameraCapability>,
    private val recorderFactory: () -> SprintRecorder,
    private val channelFactory: CaptureChannelFactory,
) {
    constructor(context: Context) : this(
        cameraManager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("CameraManager unavailable"),
        capabilities = Camera2Probe(context).probe(),
        recorderFactory = { MediaRecorderSprintRecorder() },
        channelFactory = Camera2CaptureChannelFactory(),
    )

    constructor(cameraManager: CameraManager, capabilities: List<CameraCapability>) : this(
        cameraManager = cameraManager,
        capabilities = capabilities,
        recorderFactory = { MediaRecorderSprintRecorder() },
        channelFactory = Camera2CaptureChannelFactory(),
    )

    private enum class State { IDLE, PREPARING, PREPARED, RECORDING, STOPPED, CLOSED }
    private enum class RepeatingMode { NONE, PREVIEW, RECORDING }

    private data class Plan(
        val config: CaptureConfig,
        val output: File,
        val capability: CameraCapability,
    )

    private data class PreviewUpdate(
        val plan: Plan,
        val recorder: SprintRecorder,
        val channel: CaptureChannel,
        val resumeMode: RepeatingMode,
    )

    private val lock = Any()

    private var handlerThread: HandlerThread? = null
    private val handlerDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        HandlerThread("SprintCamera").apply { start() }.also { handlerThread = it }
    }
    private val handler: Handler
        get() = handlerDelegate.value.let { Handler(it.looper) }

    private var state: State = State.IDLE
    private var prepareInFlight = false
    private var closeRequested = false
    private var handlerQuit = false
    private var recorder: SprintRecorder? = null
    private var captureChannel: CaptureChannel? = null
    private var currentPlan: Plan? = null
    private var repeatingMode = RepeatingMode.NONE
    private var previewUpdateInFlight = false

    val isClosed: Boolean
        get() = synchronized(lock) { state == State.CLOSED }

    suspend fun prepare(config: CaptureConfig, preview: Surface, output: File) {
        val plan = synchronized(lock) {
            check(state == State.IDLE) {
                "prepare() requires idle state, was $state"
            }
            val built = buildPlan(config, output)
            state = State.PREPARING
            prepareInFlight = true
            built
        }
        var pendingRecorder: SprintRecorder? = null
        var pendingChannel: CaptureChannel? = null
        try {
            pendingRecorder = recorderFactory()
            pendingRecorder.configure(plan.config, plan.output)
            pendingChannel = channelFactory.open(
                config = plan.config,
                capability = plan.capability,
                cameraManager = cameraManager,
                preview = preview,
                recorderSurface = pendingRecorder.surface,
                handlerProvider = { handler },
            )
            synchronized(lock) {
                check(state == State.PREPARING) { "Controller closed during prepare" }
                recorder = pendingRecorder
                captureChannel = pendingChannel
                currentPlan = plan
                state = State.PREPARED
            }
            pendingRecorder = null
            pendingChannel = null
        } finally {
            runCatching { pendingChannel?.close() }
            runCatching { pendingRecorder?.let { it.reset(); it.release() } }
            synchronized(lock) {
                if (state == State.PREPARING) state = State.IDLE
                prepareInFlight = false
                // If close() ran while this prepare was suspended, it deferred the handler
                // thread shutdown to us; pending resources above are already released.
                if (closeRequested) quitHandlerThreadLocked()
            }
        }
    }

    fun startPreview() {
        synchronized(lock) {
            check(state == State.PREPARED) {
                "startPreview() requires prepared state, was $state"
            }
            if (repeatingMode == RepeatingMode.PREVIEW) return
            check(repeatingMode == RepeatingMode.NONE) {
                "Preview cannot replace $repeatingMode without stopping it first"
            }
            captureChannel!!.startPreviewRepeating { handler }
            repeatingMode = RepeatingMode.PREVIEW
        }
    }

    suspend fun updatePreview(preview: Surface) {
        val (plan, activeRecorder, previousChannel, resumeMode) = synchronized(lock) {
            check(state == State.PREPARED || state == State.RECORDING) {
                "updatePreview() requires prepared or recording state, was $state"
            }
            check(!previewUpdateInFlight) { "Another preview update is already in flight" }
            previewUpdateInFlight = true
            val oldChannel = captureChannel!!
            runCatching { oldChannel.stopRepeating() }
            repeatingMode = RepeatingMode.NONE
            PreviewUpdate(currentPlan!!, recorder!!, oldChannel, if (state == State.RECORDING) RepeatingMode.RECORDING else RepeatingMode.PREVIEW)
        }
        previousChannel.close()
        var pendingChannel: CaptureChannel? = null
        try {
            pendingChannel = channelFactory.open(
                config = plan.config,
                capability = plan.capability,
                cameraManager = cameraManager,
                preview = preview,
                recorderSurface = activeRecorder.surface,
                handlerProvider = { handler },
            )
            synchronized(lock) {
                check(
                    (state == State.PREPARED || state == State.RECORDING) &&
                        captureChannel === previousChannel && recorder === activeRecorder
                ) { "Controller changed during preview update" }
                val channel = pendingChannel!!
                if (resumeMode == RepeatingMode.RECORDING) {
                    channel.startRepeating { handler }
                } else {
                    channel.startPreviewRepeating { handler }
                }
                captureChannel = channel
                repeatingMode = resumeMode
                pendingChannel = null
            }
        } finally {
            runCatching { pendingChannel?.close() }
            synchronized(lock) {
                previewUpdateInFlight = false
                if (closeRequested) quitHandlerThreadLocked()
            }
        }
    }

    fun startRecording() {
        synchronized(lock) {
            check(state == State.PREPARED) {
                "startRecording() requires prepared state, was $state"
            }
            val activeRecorder = recorder!!
            val activeChannel = captureChannel!!
            try {
                if (repeatingMode == RepeatingMode.PREVIEW) {
                    activeChannel.stopRepeating()
                    repeatingMode = RepeatingMode.NONE
                }
                activeRecorder.start()
                activeChannel.startRepeating { handler }
                repeatingMode = RepeatingMode.RECORDING
                state = State.RECORDING
            } catch (failure: Exception) {
                runCatching { activeChannel.stopRepeating() }
                runCatching { activeRecorder.stop() }
                runCatching { activeRecorder.reset(); activeRecorder.release() }
                runCatching { activeChannel.close() }
                recorder = null
                captureChannel = null
                currentPlan = null
                repeatingMode = RepeatingMode.NONE
                state = State.STOPPED
                throw IllegalStateException(
                    "startRecording failed; controller is stopped, call close() before reusing",
                    failure,
                )
            }
        }
    }

    fun stopRecording(): RecordedVideo {
        synchronized(lock) {
            check(state == State.RECORDING) {
                "stopRecording() requires recording state, was $state"
            }
            val activeRecorder = recorder!!
            val activeChannel = captureChannel!!
            val plan = currentPlan!!

            var stopFailed = false
            try {
                activeRecorder.stop()
            } catch (failure: RuntimeException) {
                stopFailed = true
                logWarn("MediaRecorder.stop failed; keeping ${plan.output} for diagnosis", failure)
            }
            activeChannel.stopRepeating()
            repeatingMode = RepeatingMode.NONE
            activeChannel.close()
            runCatching { activeRecorder.reset(); activeRecorder.release() }
            recorder = null
            captureChannel = null
            currentPlan = null
            state = State.STOPPED

            if (stopFailed) {
                throw IllegalStateException(
                    "Recording failed to stop cleanly; partial output kept at " +
                        plan.output.absolutePath,
                )
            }
            check(plan.output.isFile && plan.output.length() > 0L) {
                "Recording produced no output bytes at ${plan.output.absolutePath}"
            }
            return RecordedVideo(
                file = plan.output,
                width = plan.config.size.width,
                height = plan.config.size.height,
                frameRate = plan.config.fps,
            )
        }
    }

    fun close() {
        synchronized(lock) {
            if (state == State.CLOSED) return
            state = State.CLOSED
            closeRequested = true
            if (repeatingMode != RepeatingMode.NONE) {
                runCatching { captureChannel?.stopRepeating() }
                repeatingMode = RepeatingMode.NONE
            }
            runCatching { captureChannel?.close() }
            captureChannel = null
            runCatching { recorder?.let { it.reset(); it.release() } }
            recorder = null
            currentPlan = null
            // Suspended camera operations still need the callback thread and quit it
            // from their finally blocks after releasing pending resources.
            if (!prepareInFlight && !previewUpdateInFlight) quitHandlerThreadLocked()
        }
    }

    private fun quitHandlerThreadLocked() {
        if (handlerQuit) return
        handlerQuit = true
        runCatching { handlerThread?.quitSafely() }
    }

    private fun buildPlan(config: CaptureConfig, output: File): Plan {
        require(output.absoluteFile.parentFile?.let { it.exists() || it.mkdirs() } != false) {
            "Unable to create output directory for ${output.absolutePath}"
        }
        require(!output.exists() || output.length() == 0L) {
            "Output file already exists and is non-empty: ${output.absolutePath}"
        }
        require(config.size.width > 0 && config.size.height > 0) { "Video size must be positive" }
        require(config.fps > 0) { "fps must be positive" }
        val capability = capabilities.firstOrNull { it.id == config.cameraId }
            ?: throw IllegalArgumentException(
                "Unknown cameraId ${config.cameraId}; probed: ${capabilities.map { it.id }}",
            )
        if (isHighSpeedCapture(config.fps)) {
            capability.selectHighSpeedMode(config.size, config.fps)
        } else {
            capability.selectTargetFpsRange(config.fps)
        }
        return Plan(config, output.absoluteFile, capability)
    }

    private companion object {
        const val TAG = "SprintCameraController"

        fun logWarn(message: String, throwable: Throwable) {
            runCatching { Log.w(TAG, message, throwable) }
        }
    }
}
