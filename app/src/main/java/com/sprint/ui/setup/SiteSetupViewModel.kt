package com.sprint.ui.setup

import androidx.lifecycle.ViewModel
import com.sprint.camera.CameraCapability
import com.sprint.camera.CaptureResolution
import com.sprint.camera.VideoSize
import com.sprint.camera.resolveCaptureConfig
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.TimingConfig
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.data.defaultGatePair
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class GateRole { START, FINISH }

data class GateValidation(
    val isValid: Boolean,
    val warnings: List<String>,
)

data class SiteSetupUiState(
    val templateId: String,
    val templateName: String,
    val target: TestTarget,
    val runUpMeters: Double,
    val distanceMeters: Double,
    val decelMeters: Double,
    val direction: RunningDirection,
    val gates: GatePair,
    val gateValidation: GateValidation,
    val selectedCameraId: String,
    val lensLabel: String,
    val requestedFps: Int,
    val captureResolution: CaptureResolution,
    val showReferenceOverlay: Boolean,
    val referenceImagePath: String?,
    val globalTiming: TimingConfig,
    val siteTiming: TimingConfig,
    val sessionTiming: TimingConfig,
    val effectiveTiming: TimingConfig,
)

class SiteSetupViewModel(
    initialTemplate: SiteTemplate? = null,
    initialGlobalTiming: TimingConfig = TimingConfig(),
    initialSiteTiming: TimingConfig? = null,
    initialSessionTiming: TimingConfig? = null,
    initialCapabilities: List<CameraCapability> = emptyList(),
    initialGates: GatePair = initialTemplate?.gates ?: defaultGatePair(),
    initialDirection: RunningDirection = initialTemplate?.direction ?: RunningDirection.LeftToRight,
    initialRequestedFps: Int = initialTemplate?.fps ?: com.sprint.data.DEFAULT_CAPTURE_FPS,
) : ViewModel() {
    private var availableCapabilities: List<CameraCapability> = initialCapabilities
    private val preferredCameraId: String = initialTemplate?.cameraId.orEmpty()
    private val templateIdInternal: String = initialTemplate?.id ?: UUID.randomUUID().toString()
    private val initialLastUsedAtEpochMs: Long = initialTemplate?.lastUsedAtEpochMs ?: 0L

    private val _globalTiming = MutableStateFlow(initialGlobalTiming)
    val globalTiming: StateFlow<TimingConfig> = _globalTiming.asStateFlow()

    private val _siteOverride = MutableStateFlow(
        initialSiteTiming ?: initialTemplate?.let { TimingConfig(it.prepSeconds, it.windowSeconds) },
    )
    val siteOverride: StateFlow<TimingConfig?> = _siteOverride.asStateFlow()

    private val _sessionOverride = MutableStateFlow(initialSessionTiming)
    val sessionOverride: StateFlow<TimingConfig?> = _sessionOverride.asStateFlow()

    private val _siteTiming = MutableStateFlow(TimingConfig())
    val siteTiming: StateFlow<TimingConfig> = _siteTiming.asStateFlow()

    private val _sessionTiming = MutableStateFlow(TimingConfig())
    val sessionTiming: StateFlow<TimingConfig> = _sessionTiming.asStateFlow()

    private val _effectiveTiming = MutableStateFlow(TimingConfig())
    val effectiveTiming: StateFlow<TimingConfig> = _effectiveTiming.asStateFlow()

    private var selectedCameraIdInternal: String =
        initialTemplate?.cameraId?.takeIf { id -> id.isNotBlank() && initialCapabilities.any { it.id == id } }
            ?: initialCapabilities.firstOrNull()?.id.orEmpty()
    private var requestedFpsInternal: Int = initialRequestedFps

    private val _uiState = MutableStateFlow(
        buildInitialUiState(initialTemplate, initialGates, initialDirection, initialRequestedFps),
    )
    val uiState: StateFlow<SiteSetupUiState> = _uiState.asStateFlow()

    private var runUpEdited: Boolean = initialTemplate != null
    private var decelEdited: Boolean = initialTemplate != null

    init {
        refreshTimings()
    }

    private fun buildInitialUiState(
        base: SiteTemplate?,
        gates: GatePair,
        direction: RunningDirection,
        requestedFps: Int,
    ): SiteSetupUiState {
        val capability = availableCapabilities.firstOrNull { it.id == selectedCameraIdInternal }
        val preferredSize = VideoSize(base?.videoWidth ?: 1920, base?.videoHeight ?: 1080)
        return SiteSetupUiState(
            templateId = templateIdInternal,
            templateName = base?.name ?: "标准跑道",
            target = base?.target ?: TestTarget.MaxSpeed,
            runUpMeters = base?.runUpMeters ?: 30.0,
            distanceMeters = base?.distanceMeters ?: 10.0,
            decelMeters = base?.decelMeters ?: 20.0,
            direction = direction,
            gates = gates,
            gateValidation = validateGates(gates, direction),
            selectedCameraId = selectedCameraIdInternal,
            lensLabel = capability?.displayName ?: base?.effectiveLensLabel ?: "未选择镜头",
            requestedFps = requestedFps,
            captureResolution = resolveCaptureConfig(capability, requestedFps, preferredSize),
            showReferenceOverlay = true,
            referenceImagePath = base?.referenceImagePath,
            globalTiming = _globalTiming.value,
            siteTiming = _siteTiming.value,
            sessionTiming = _sessionTiming.value,
            effectiveTiming = _effectiveTiming.value,
        )
    }

    private fun refreshTimings() {
        val site = _siteOverride.value ?: _globalTiming.value
        val session = _sessionOverride.value ?: site
        _siteTiming.value = site
        _sessionTiming.value = session
        _effectiveTiming.value = session
        _uiState.value = _uiState.value.copy(
            globalTiming = _globalTiming.value,
            siteTiming = site,
            sessionTiming = session,
            effectiveTiming = session,
        )
    }

    private inline fun updateUi(transform: (SiteSetupUiState) -> SiteSetupUiState) {
        val next = transform(_uiState.value)
        _uiState.value = next
    }

    fun setGlobalPrep(value: String): Boolean = value.trim().toIntOrNull()?.let { setGlobalPrep(it) } ?: false
    fun setGlobalPrep(seconds: Int): Boolean {
        if (seconds !in MIN_PREP_SECONDS..MAX_SECONDS) return false
        _globalTiming.value = TimingConfig(seconds, _globalTiming.value.windowSeconds)
        refreshTimings()
        return true
    }

    fun setGlobalWindow(value: String): Boolean = value.trim().toIntOrNull()?.let { setGlobalWindow(it) } ?: false
    fun setGlobalWindow(seconds: Int): Boolean {
        if (seconds !in MIN_WINDOW_SECONDS..MAX_SECONDS) return false
        _globalTiming.value = TimingConfig(_globalTiming.value.prepSeconds, seconds)
        refreshTimings()
        return true
    }

    fun setSitePrep(value: String): Boolean = value.trim().toIntOrNull()?.let { setSitePrep(it) } ?: false
    fun setSitePrep(seconds: Int): Boolean {
        if (seconds !in MIN_PREP_SECONDS..MAX_SECONDS) return false
        _siteOverride.value = TimingConfig(seconds, _siteTiming.value.windowSeconds)
        refreshTimings()
        return true
    }

    fun setSiteWindow(value: String): Boolean = value.trim().toIntOrNull()?.let { setSiteWindow(it) } ?: false
    fun setSiteWindow(seconds: Int): Boolean {
        if (seconds !in MIN_WINDOW_SECONDS..MAX_SECONDS) return false
        _siteOverride.value = TimingConfig(_siteTiming.value.prepSeconds, seconds)
        refreshTimings()
        return true
    }

    fun setSessionPrep(value: String): Boolean = value.trim().toIntOrNull()?.let { setSessionPrep(it) } ?: false
    fun setSessionPrep(seconds: Int): Boolean {
        if (seconds !in MIN_PREP_SECONDS..MAX_SECONDS) return false
        _sessionOverride.value = TimingConfig(seconds, _sessionTiming.value.windowSeconds)
        refreshTimings()
        return true
    }

    fun setSessionWindow(value: String): Boolean = value.trim().toIntOrNull()?.let { setSessionWindow(it) } ?: false
    fun setSessionWindow(seconds: Int): Boolean {
        if (seconds !in MIN_WINDOW_SECONDS..MAX_SECONDS) return false
        _sessionOverride.value = TimingConfig(_sessionTiming.value.prepSeconds, seconds)
        refreshTimings()
        return true
    }

    fun clearSessionOverride() {
        _sessionOverride.value = null
        refreshTimings()
    }

    fun clearSiteOverride() {
        _siteOverride.value = null
        refreshTimings()
    }

    fun setTemplateName(name: String) = updateUi { it.copy(templateName = name) }

    fun setTarget(target: TestTarget) = updateUi { state ->
        val newRunUp = if (target == TestTarget.MaxSpeed && !runUpEdited) 30.0 else state.runUpMeters
        val newDecel = if (target == TestTarget.MaxSpeed && !decelEdited) 20.0 else state.decelMeters
        state.copy(target = target, runUpMeters = newRunUp, decelMeters = newDecel)
    }

    fun updateRunUp(meters: Double): Boolean {
        if (!meters.isFinite() || meters < 0.0 || meters > 200.0) return false
        runUpEdited = true
        updateUi { it.copy(runUpMeters = meters) }
        return true
    }

    fun updateDistance(meters: Double): Boolean {
        if (!meters.isFinite() || meters < 1.0 || meters > 50.0) return false
        updateUi { it.copy(distanceMeters = meters) }
        return true
    }

    fun updateDecel(meters: Double): Boolean {
        if (!meters.isFinite() || meters < 0.0 || meters > 200.0) return false
        decelEdited = true
        updateUi { it.copy(decelMeters = meters) }
        return true
    }

    fun toggleDirection() = setDirection(
        if (_uiState.value.direction == RunningDirection.LeftToRight) {
            RunningDirection.RightToLeft
        } else {
            RunningDirection.LeftToRight
        },
    )

    fun setDirection(direction: RunningDirection) = updateUi { state ->
        if (state.direction == direction) {
            state
        } else {
            val flipped = GatePair(
                start = Gate(state.gates.finish.b, state.gates.finish.a),
                finish = Gate(state.gates.start.b, state.gates.start.a),
            )
            state.copy(
                direction = direction,
                gates = flipped,
                gateValidation = validateGates(flipped, direction),
            )
        }
    }

    fun applyDerivedGatePair(gates: GatePair, direction: RunningDirection) {
        _uiState.value = _uiState.value.copy(
            gates = gates,
            direction = direction,
            gateValidation = validateGates(gates, direction),
        )
    }

    fun moveGate(role: GateRole, dxNorm: Float, dyNorm: Float) = updateUi { state ->
        val updated = if (role == GateRole.START) {
            state.gates.copy(start = translatedGate(state.gates.start, dxNorm, dyNorm))
        } else {
            state.gates.copy(finish = translatedGate(state.gates.finish, dxNorm, dyNorm))
        }
        state.copy(gates = updated, gateValidation = validateGates(updated, state.direction))
    }

    fun dragEndpoint(role: GateRole, endpointA: Boolean, dxNorm: Float, dyNorm: Float) = updateUi { state ->
        val targetGate = if (role == GateRole.START) state.gates.start else state.gates.finish
        val current = if (endpointA) targetGate.a else targetGate.b
        val moved = Point(
            (current.x + dxNorm).coerceIn(MIN_COORD, MAX_COORD),
            (current.y + dyNorm).coerceIn(MIN_COORD, MAX_COORD),
        )
        val newGate = if (endpointA) targetGate.copy(a = moved) else targetGate.copy(b = moved)
        val updated = if (role == GateRole.START) {
            state.gates.copy(start = newGate)
        } else {
            state.gates.copy(finish = newGate)
        }
        state.copy(gates = updated, gateValidation = validateGates(updated, state.direction))
    }

    fun setGateCenterXPercent(role: GateRole, percent: Double): Boolean {
        if (!percent.isFinite() || percent !in 0.0..100.0) return false
        val x = (percent / 100.0).toFloat().coerceIn(MIN_COORD, MAX_COORD)
        moveGate(role, dxNorm = x - gateCenterX(currentGate(role)), dyNorm = 0f)
        return true
    }

    fun setGateAngleDegrees(role: GateRole, degrees: Double): Boolean {
        if (!degrees.isFinite() || degrees !in -80.0..80.0) return false
        val gate = currentGate(role)
        val centerX = (gate.a.x + gate.b.x) / 2f
        val centerY = (gate.a.y + gate.b.y) / 2f
        val halfLength = hypot((gate.b.x - gate.a.x).toDouble(), (gate.b.y - gate.a.y).toDouble()) / 2.0
        if (halfLength <= 0.0) return false
        val radians = Math.toRadians(degrees)
        val dx = (sin(radians) * halfLength).toFloat()
        val dy = (-cos(radians) * halfLength).toFloat()
        val endpoints = listOf(
            Point(centerX - dx, centerY - dy),
            Point(centerX + dx, centerY + dy),
        )
        if (endpoints.any { it.x !in MIN_COORD..MAX_COORD || it.y !in MIN_COORD..MAX_COORD }) return false
        val updatedGate = Gate(endpoints[0], endpoints[1])
        val updated = if (role == GateRole.START) {
            _uiState.value.gates.copy(start = updatedGate)
        } else {
            _uiState.value.gates.copy(finish = updatedGate)
        }
        updateUi { it.copy(gates = updated, gateValidation = validateGates(updated, it.direction)) }
        return true
    }

    private fun currentGate(role: GateRole): Gate =
        if (role == GateRole.START) _uiState.value.gates.start else _uiState.value.gates.finish

    fun updateCapabilities(capabilities: List<CameraCapability>) {
        if (availableCapabilities == capabilities) return
        availableCapabilities = capabilities
        val selectedId = sequenceOf(selectedCameraIdInternal, preferredCameraId)
            .firstOrNull { id -> id.isNotBlank() && capabilities.any { it.id == id } }
            ?: capabilities.firstOrNull()?.id.orEmpty()
        selectedCameraIdInternal = selectedId
        updateUi { state ->
            val capability = capabilities.firstOrNull { it.id == selectedId }
            state.copy(
                selectedCameraId = selectedId,
                lensLabel = capability?.displayName ?: state.lensLabel,
                captureResolution = resolveCaptureConfig(
                    capability = capability,
                    requestedFps = requestedFpsInternal,
                    preferredSize = state.captureResolution.size,
                ),
            )
        }
    }

    fun selectCamera(cameraId: String, fps: Int = requestedFpsInternal) {
        selectedCameraIdInternal = cameraId
        requestedFpsInternal = fps
        updateUi {
            val capability = availableCapabilities.firstOrNull { cap -> cap.id == cameraId }
            val resolution = resolveCaptureConfig(capability, fps, it.captureResolution.size)
            it.copy(
                selectedCameraId = cameraId,
                lensLabel = capability?.displayName ?: it.lensLabel,
                requestedFps = fps,
                captureResolution = resolution,
            )
        }
    }

    fun cycleLens() {
        if (availableCapabilities.isEmpty()) return
        val ids = availableCapabilities.map { it.id }
        val nextIndex = (ids.indexOf(selectedCameraIdInternal) + 1).mod(ids.size)
        selectCamera(ids[nextIndex], requestedFpsInternal)
    }

    fun selectFps(fps: Int) {
        requestedFpsInternal = fps
        updateUi {
            val capability = availableCapabilities.firstOrNull { cap -> cap.id == it.selectedCameraId }
            it.copy(requestedFps = fps, captureResolution = resolveCaptureConfig(capability, fps, it.captureResolution.size))
        }
    }

    fun setReferenceOverlay(enabled: Boolean) = updateUi { it.copy(showReferenceOverlay = enabled) }

    fun buildTemplate(name: String = _uiState.value.templateName, referenceImagePath: String? = _uiState.value.referenceImagePath): SiteTemplate? {
        val state = _uiState.value
        if (!state.gateValidation.isValid) return null
        val resolution = state.captureResolution
        return SiteTemplate(
            id = state.templateId,
            name = name.ifBlank { "未命名单场地" },
            target = state.target,
            runUpMeters = state.runUpMeters,
            distanceMeters = state.distanceMeters,
            decelMeters = state.decelMeters,
            prepSeconds = state.siteTiming.prepSeconds,
            windowSeconds = state.siteTiming.windowSeconds,
            cameraId = resolution.config?.cameraId.orEmpty(),
            lensLabel = state.lensLabel,
            videoWidth = resolution.size.width,
            videoHeight = resolution.size.height,
            fps = resolution.actualFps ?: state.requestedFps,
            direction = state.direction,
            gates = state.gates,
            referenceImagePath = referenceImagePath ?: state.referenceImagePath,
            updatedAtEpochMs = System.currentTimeMillis(),
            lastUsedAtEpochMs = initialLastUsedAtEpochMs,
        ).also { _uiState.value = _uiState.value.copy(templateName = it.name, referenceImagePath = it.referenceImagePath) }
    }

    companion object {
        const val MIN_PREP_SECONDS = 5
        const val MIN_WINDOW_SECONDS = 10
        const val MAX_SECONDS = 3600
        const val MIN_COORD = 0.05f
        const val MAX_COORD = 0.95f
        const val MIN_GATE_SEPARATION = 0.12f
    }
}

fun gateCenterX(gate: Gate): Float = (gate.a.x + gate.b.x) / 2f

fun gateAngleDegrees(gate: Gate): Float {
    val dx = gate.b.x - gate.a.x
    val dy = gate.b.y - gate.a.y
    return Math.toDegrees(atan2(dx.toDouble(), (-dy).toDouble())).toFloat()
}

private fun translatedGate(gate: Gate, dxNorm: Float, dyNorm: Float): Gate {
    val minX = minOf(gate.a.x, gate.b.x)
    val maxX = maxOf(gate.a.x, gate.b.x)
    val minY = minOf(gate.a.y, gate.b.y)
    val maxY = maxOf(gate.a.y, gate.b.y)
    val allowedDx = dxNorm.coerceIn(SiteSetupViewModel.MIN_COORD - minX, SiteSetupViewModel.MAX_COORD - maxX)
    val allowedDy = dyNorm.coerceIn(SiteSetupViewModel.MIN_COORD - minY, SiteSetupViewModel.MAX_COORD - maxY)
    return Gate(
        Point(gate.a.x + allowedDx, gate.a.y + allowedDy),
        Point(gate.b.x + allowedDx, gate.b.y + allowedDy),
    )
}

fun validateGates(gates: GatePair, direction: RunningDirection): GateValidation {
    val warnings = mutableListOf<String>()
    val coords = listOf(gates.start.a, gates.start.b, gates.finish.a, gates.finish.b)
    if (coords.any { it.x !in 0.04f..0.96f || it.y !in 0.04f..0.96f }) {
        warnings += "门线超出安全区域，请移回画面内部并保留过线余量"
    }
    val startLength = hypot(
        (gates.start.b.x - gates.start.a.x).toDouble(),
        (gates.start.b.y - gates.start.a.y).toDouble(),
    )
    val finishLength = hypot(
        (gates.finish.b.x - gates.finish.a.x).toDouble(),
        (gates.finish.b.y - gates.finish.a.y).toDouble(),
    )
    if (startLength < 0.12 || finishLength < 0.12) {
        warnings += "门线过短，请覆盖过线区域"
    }
    val startX = gateCenterX(gates.start)
    val finishX = gateCenterX(gates.finish)
    if (hypot((startX - finishX).toDouble(), (gates.start.a.y - gates.finish.a.y).toDouble()) < SiteSetupViewModel.MIN_GATE_SEPARATION) {
        warnings += "起点与终点门线距离过近，无法保留人体过线余量"
    }
    if (segmentsIntersect(gates.start, gates.finish)) {
        warnings += "起点与终点门线交叉，请分开两条门线"
    }
    if (direction == RunningDirection.LeftToRight && startX >= finishX) {
        warnings += "当前方向为左到右：起点门线应位于终点左侧（可交换跑动方向）"
    }
    if (direction == RunningDirection.RightToLeft && startX <= finishX) {
        warnings += "当前方向为右到左：起点门线应位于终点右侧（可交换跑动方向）"
    }
    return GateValidation(isValid = warnings.isEmpty(), warnings = warnings)
}

private fun segmentsIntersect(g1: Gate, g2: Gate): Boolean {
    fun cross(o: Point, a: Point, b: Point): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
    val d1 = cross(g2.a, g2.b, g1.a)
    val d2 = cross(g2.a, g2.b, g1.b)
    val d3 = cross(g1.a, g1.b, g2.a)
    val d4 = cross(g1.a, g1.b, g2.b)
    return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) &&
        ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
}

fun formatMeters(value: Double): String =
    if (value % 1.0 == 0.0) value.roundToInt().toString() else "%.1f".format(value)
