package com.sprint.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.util.Log
import android.util.Range
import android.view.Surface
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Registers an async camera operation and suspends until its callback fires. On the success path
 * the resource is handed to the resuming coroutine; if the coroutine was cancelled in the race
 * window before the callback ran, [close] releases the resource instead, so exactly one side
 * owns it. Failure callbacks fire after the resource is already closed by the caller.
 */
internal suspend fun <T> awaitCameraResource(
    close: (T) -> Unit,
    register: (success: (T) -> Unit, failure: (Throwable) -> Unit) -> Unit,
): T = suspendCancellableCoroutine { continuation ->
    register(
        { resource -> continuation.resume(resource) { close(resource) } },
        { error ->
            if (continuation.isActive) {
                runCatching { continuation.resumeWithException(error) }
            }
        },
    )
}

internal interface SprintRecorder {
    val surface: Surface?

    fun configure(config: CaptureConfig, output: File)

    fun start()

    fun stop()

    fun reset()

    fun release()
}

internal class MediaRecorderSprintRecorder : SprintRecorder {
    private val delegate = MediaRecorder()

    override val surface: Surface?
        get() = delegate.surface

    override fun configure(config: CaptureConfig, output: File) {
        val parameters = mediaRecorderEncodingParameters(config)
        delegate.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        delegate.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        delegate.setVideoSize(parameters.width, parameters.height)
        delegate.setVideoEncodingBitRate(parameters.bitRate)
        delegate.setVideoFrameRate(parameters.frameRate)
        delegate.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        delegate.setOutputFile(output.absolutePath)
        delegate.prepare()
    }

    override fun start() = delegate.start()

    override fun stop() = delegate.stop()

    override fun reset() = delegate.reset()

    override fun release() = delegate.release()
}

internal interface CaptureChannel {
    fun startPreviewRepeating(handlerProvider: () -> Handler)

    fun startRepeating(handlerProvider: () -> Handler)

    fun stopRepeating()

    fun close()
}

internal interface CaptureChannelFactory {
    suspend fun open(
        config: CaptureConfig,
        capability: CameraCapability,
        cameraManager: CameraManager?,
        preview: Surface?,
        recorderSurface: Surface?,
        handlerProvider: () -> Handler,
    ): CaptureChannel
}

internal fun normalSessionRequestFps(configuredFps: Int): Int = configuredFps

internal enum class CaptureSessionMode { NORMAL, CONSTRAINED_HIGH_SPEED }

internal enum class PreviewRequestTemplate { PREVIEW, RECORD }

internal fun captureSessionMode(configuredFps: Int): CaptureSessionMode =
    if (isHighSpeedCapture(configuredFps)) {
        CaptureSessionMode.CONSTRAINED_HIGH_SPEED
    } else {
        CaptureSessionMode.NORMAL
    }

internal fun previewRequestTemplate(configuredFps: Int): PreviewRequestTemplate =
    if (configuredFps >= 60 && captureSessionMode(configuredFps) == CaptureSessionMode.NORMAL) {
        PreviewRequestTemplate.RECORD
    } else {
        PreviewRequestTemplate.PREVIEW
    }

internal data class MediaRecorderEncodingParameters(
    val width: Int,
    val height: Int,
    val bitRate: Int,
    val frameRate: Int,
)

internal fun mediaRecorderEncodingParameters(config: CaptureConfig): MediaRecorderEncodingParameters =
    MediaRecorderEncodingParameters(
        width = config.size.width,
        height = config.size.height,
        bitRate = (config.size.width.toLong() * config.size.height * config.fps * 2 / 10)
            .coerceAtLeast(8_000_000L).toInt(),
        frameRate = config.fps,
    )

internal fun sensorFpsFromIntervals(totalIntervalNs: Long, intervalCount: Int): Double? =
    if (totalIntervalNs > 0L && intervalCount > 0) {
        intervalCount * 1_000_000_000.0 / totalIntervalNs
    } else {
        null
    }

internal class Camera2CaptureChannelFactory : CaptureChannelFactory {
    override suspend fun open(
        config: CaptureConfig,
        capability: CameraCapability,
        cameraManager: CameraManager?,
        preview: Surface?,
        recorderSurface: Surface?,
        handlerProvider: () -> Handler,
    ): CaptureChannel {
        val handler = handlerProvider()
        val manager = requireNotNull(cameraManager) { "CameraManager required for Camera2 capture" }
        val previewSurface = requireNotNull(preview) { "Preview surface required" }
        val outputSurface = requireNotNull(recorderSurface) { "Recorder surface required" }
        val device = openDevice(manager, config.cameraId, handler)
        try {
            val session = createSession(
                device = device,
                cameraManager = manager,
                cameraId = config.cameraId,
                preview = previewSurface,
                recorderSurface = outputSurface,
                mode = captureSessionMode(config.fps),
                handler = handler,
            )
            try {
                val previewRequest = buildRequest(
                    cameraManager = manager,
                    device = device,
                    config = config,
                    capability = capability,
                    template = when (previewRequestTemplate(config.fps)) {
                        PreviewRequestTemplate.PREVIEW -> CameraDevice.TEMPLATE_PREVIEW
                        PreviewRequestTemplate.RECORD -> CameraDevice.TEMPLATE_RECORD
                    },
                    preview = previewSurface,
                    recorderSurface = null,
                    previewOnly = true,
                )
                val recordingRequest = buildRequest(
                    cameraManager = manager,
                    device = device,
                    config = config,
                    capability = capability,
                    template = CameraDevice.TEMPLATE_RECORD,
                    preview = previewSurface,
                    recorderSurface = outputSurface,
                    previewOnly = false,
                )
                return if (session is CameraConstrainedHighSpeedCaptureSession) {
                    Camera2CaptureChannel(
                        cameraId = config.cameraId,
                        device = device,
                        session = session,
                        previewRepeating = session.createHighSpeedRequestList(previewRequest),
                        recordingRepeating = session.createHighSpeedRequestList(recordingRequest),
                    )
                } else {
                    Camera2CaptureChannel(
                        config.cameraId,
                        device,
                        session,
                        listOf(previewRequest),
                        listOf(recordingRequest),
                    )
                }
            } catch (throwable: Throwable) {
                session.close()
                throw throwable
            }
        } catch (throwable: Throwable) {
            device.close()
            throw throwable
        }
    }

    private suspend fun openDevice(
        cameraManager: CameraManager,
        cameraId: String,
        handler: Handler,
    ): CameraDevice = awaitCameraResource(close = { it.close() }) { success, failure ->
        cameraManager.openCamera(
            cameraId,
            object : CameraDevice.StateCallback() {
                override fun onOpened(opened: CameraDevice) = success(opened)

                override fun onDisconnected(disconnected: CameraDevice) {
                    disconnected.close()
                    failure(IllegalStateException("Camera $cameraId disconnected while opening"))
                }

                override fun onError(failed: CameraDevice, error: Int) {
                    failed.close()
                    failure(IllegalStateException("Camera $cameraId failed to open, error=$error"))
                }
            },
            handler,
        )
    }

    private fun targetFpsRange(capability: CameraCapability, config: CaptureConfig): FpsRange =
        if (isHighSpeedCapture(config.fps)) {
            capability.selectHighSpeedMode(config.size, config.fps).range
        } else {
            capability.selectTargetFpsRange(normalSessionRequestFps(config.fps))
        }

    private suspend fun createSession(
        device: CameraDevice,
        cameraManager: CameraManager,
        cameraId: String,
        preview: Surface,
        recorderSurface: Surface,
        mode: CaptureSessionMode,
        handler: Handler,
    ): CameraCaptureSession = awaitCameraResource(close = { it.close() }) { success, failure ->
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(configured: CameraCaptureSession) = success(configured)

            override fun onConfigureFailed(failed: CameraCaptureSession) {
                failed.close()
                failure(IllegalStateException("Capture session configuration failed"))
            }
        }
        if (mode == CaptureSessionMode.CONSTRAINED_HIGH_SPEED) {
            device.createConstrainedHighSpeedCaptureSession(
                listOf(preview, recorderSurface),
                callback,
                handler,
            )
        } else {
            val previewOutput = OutputConfiguration(preview)
            val recorderOutput = OutputConfiguration(recorderSurface)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val supportedUseCases = cameraManager.getCameraCharacteristics(cameraId)
                    .get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES)
                val videoRecordUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong()
                if (supportedUseCases != null && supportedUseCases.contains(videoRecordUseCase)) {
                    recorderOutput.setStreamUseCase(videoRecordUseCase)
                }
            }
            val configuration = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                listOf(previewOutput, recorderOutput),
                Executor { command -> handler.post(command) },
                callback,
            )
            device.createCaptureSession(configuration)
        }
    }

    private fun buildRequest(
        cameraManager: CameraManager,
        device: CameraDevice,
        config: CaptureConfig,
        capability: CameraCapability,
        template: Int,
        preview: Surface?,
        recorderSurface: Surface?,
        previewOnly: Boolean,
    ): CaptureRequest {
        val builder = device.createCaptureRequest(template)
        preview?.let(builder::addTarget)
        recorderSurface?.let(builder::addTarget)
        val range = targetFpsRange(capability, config)
        builder.set(
            CaptureRequest.CONTROL_AE_MODE,
            CaptureRequest.CONTROL_AE_MODE_ON,
        )
        builder.set(
            CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
            Range(range.min, range.max),
        )
        Log.i(
            TAG,
            "Camera ${config.cameraId} ${if (previewOnly) "preview" else "record"} " +
                "template=$template, AE_TARGET_FPS_RANGE=[${range.min}, ${range.max}], " +
                "targets=${listOfNotNull(preview, recorderSurface).size}",
        )
        applyStabilization(cameraManager, builder, config)
        return builder.build()
    }

    private fun applyStabilization(
        cameraManager: CameraManager,
        builder: CaptureRequest.Builder,
        config: CaptureConfig,
    ) {
        val available = cameraManager.getCameraCharacteristics(config.cameraId).get(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
        ) ?: intArrayOf()
        val offAvailable = available.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        val onAvailable = available.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        when {
            config.stabilization && onAvailable -> builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON,
            )
            config.stabilization -> throw IllegalArgumentException(
                "Video stabilization requested but camera ${config.cameraId} supports only " +
                    available.toList(),
            )
            offAvailable -> builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
            )
        }
    }

    private class Camera2CaptureChannel(
        cameraId: String,
        private val device: CameraDevice,
        private val session: CameraCaptureSession,
        private val previewRepeating: List<CaptureRequest>,
        private val recordingRepeating: List<CaptureRequest>,
    ) : CaptureChannel {
        private val captureDiagnostics = SensorFrameRateDiagnostics(cameraId)

        override fun startPreviewRepeating(handlerProvider: () -> Handler) {
            startRepeating(previewRepeating, handlerProvider(), "preview")
        }

        override fun startRepeating(handlerProvider: () -> Handler) {
            startRepeating(recordingRepeating, handlerProvider(), "record")
        }

        private fun startRepeating(requests: List<CaptureRequest>, handler: Handler, mode: String) {
            captureDiagnostics.start(mode)
            try {
                if (session is CameraConstrainedHighSpeedCaptureSession) {
                    session.setRepeatingBurst(requests, captureDiagnostics, handler)
                } else {
                    session.setRepeatingRequest(requests.first(), captureDiagnostics, handler)
                }
            } catch (failure: Exception) {
                captureDiagnostics.stop()
                throw failure
            }
        }

        override fun stopRepeating() {
            runCatching { session.stopRepeating() }
                .onFailure { runCatching { Log.w(TAG, "stopRepeating failed", it) } }
            captureDiagnostics.stop()
        }

        override fun close() {
            captureDiagnostics.stop()
            runCatching { session.close() }
            runCatching { device.close() }
        }
    }

    private class SensorFrameRateDiagnostics(
        private val cameraId: String,
    ) : CameraCaptureSession.CaptureCallback() {
        private var active = false
        private var mode = "preview"
        private var completedResults = 0
        private var previousSensorTimestampNs: Long? = null
        private var intervalTotalNs = 0L
        private var intervalCount = 0

        @Synchronized
        fun start(mode: String) {
            this.mode = mode
            active = true
            completedResults = 0
            previousSensorTimestampNs = null
            resetWindow()
        }

        @Synchronized
        fun stop() {
            active = false
            previousSensorTimestampNs = null
            resetWindow()
        }

        @Synchronized
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            if (!active) return
            val timestampNs = result.get(CaptureResult.SENSOR_TIMESTAMP)
            if (timestampNs != null) {
                previousSensorTimestampNs?.let { previousNs ->
                    val intervalNs = timestampNs - previousNs
                    if (intervalNs > 0L) {
                        intervalTotalNs += intervalNs
                        intervalCount++
                    }
                }
            }
            previousSensorTimestampNs = timestampNs
            completedResults++
            if (completedResults % RESULTS_PER_LOG != 0) return

            val measuredFps = sensorFpsFromIntervals(intervalTotalNs, intervalCount)
                ?.let { String.format(Locale.US, "%.2f", it) }
                ?: "unavailable"
            val frameDurationNs = result.get(CaptureResult.SENSOR_FRAME_DURATION)
            val aeRange = result.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE)
            runCatching {
                Log.i(
                    TAG,
                    "Camera $cameraId $mode completed=$completedResults, " +
                        "measuredFps=$measuredFps, sensorFrameDurationNs=$frameDurationNs, " +
                        "AE_TARGET_FPS_RANGE=$aeRange, intervals=$intervalCount",
                )
            }
            resetWindow()
        }

        private fun resetWindow() {
            intervalTotalNs = 0L
            intervalCount = 0
        }

        private companion object {
            const val TAG = "SensorFrameRateDiagnostics"
            const val RESULTS_PER_LOG = 60
        }
    }

    private companion object {
        const val TAG = "Camera2CaptureChannelFactory"
    }
}
