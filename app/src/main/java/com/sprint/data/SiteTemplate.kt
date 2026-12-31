package com.sprint.data

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.roundToInt

const val DEFAULT_CAPTURE_FPS: Int = 120

enum class RunningDirection {
    LeftToRight,
    RightToLeft,
}

fun defaultGatePair(): GatePair = GatePair(
    start = Gate(Point(0.30f, 0.82f), Point(0.30f, 0.18f)),
    finish = Gate(Point(0.72f, 0.82f), Point(0.72f, 0.18f)),
)

data class SiteTemplate(
    val id: String,
    val name: String,
    val target: TestTarget = TestTarget.MaxSpeed,
    val runUpMeters: Double = 30.0,
    val distanceMeters: Double = 10.0,
    val decelMeters: Double = 20.0,
    val prepSeconds: Int = 60,
    val windowSeconds: Int = 60,
    val cameraId: String = "",
    val lensLabel: String = "",
    val videoWidth: Int = 1920,
    val videoHeight: Int = 1080,
    val fps: Int = DEFAULT_CAPTURE_FPS,
    val direction: RunningDirection = RunningDirection.LeftToRight,
    val gates: GatePair = defaultGatePair(),
    val referenceImagePath: String? = null,
    val updatedAtEpochMs: Long = 0L,
    val lastUsedAtEpochMs: Long = 0L,
) {
    val protocolKey: ProtocolKey
        get() = ProtocolKey(
            target = target,
            runUpCm = (runUpMeters * 100.0).roundToInt(),
            distanceMm = (distanceMeters * 1000.0).roundToInt(),
        )

    val effectiveLensLabel: String
        get() = lensLabel.ifBlank { if (cameraId.isBlank()) "默认镜头" else "镜头 $cameraId" }
}

object SiteTemplateCodec {
    private const val FIELD_SEPARATOR = '\t'
    private const val ROW_SEPARATOR = "\n"
    private const val NULL_PATH = "-"

    fun encodeList(templates: List<SiteTemplate>): String =
        templates.joinToString(ROW_SEPARATOR, transform = ::encodeOne)

    fun decodeList(raw: String?): List<SiteTemplate> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ROW_SEPARATOR)
            .mapNotNull { line -> if (line.isBlank()) null else runCatching { decodeOne(line) }.getOrNull() }
    }

    private fun encodeOne(t: SiteTemplate): String = listOf(
        b64(t.id),
        b64(t.name),
        t.target.name,
        t.runUpMeters.toString(),
        t.distanceMeters.toString(),
        t.decelMeters.toString(),
        t.prepSeconds.toString(),
        t.windowSeconds.toString(),
        b64(t.cameraId),
        b64(t.lensLabel),
        t.videoWidth.toString(),
        t.videoHeight.toString(),
        t.fps.toString(),
        t.direction.name,
        t.gates.start.a.x.toString(),
        t.gates.start.a.y.toString(),
        t.gates.start.b.x.toString(),
        t.gates.start.b.y.toString(),
        t.gates.finish.a.x.toString(),
        t.gates.finish.a.y.toString(),
        t.gates.finish.b.x.toString(),
        t.gates.finish.b.y.toString(),
        t.referenceImagePath?.let(::b64) ?: NULL_PATH,
        t.updatedAtEpochMs.toString(),
        t.lastUsedAtEpochMs.toString(),
    ).joinToString(FIELD_SEPARATOR.toString())

    private fun decodeOne(line: String): SiteTemplate {
        val p = line.split(FIELD_SEPARATOR)
        require(p.size == 24 || p.size == 25) { "Expected 24 or 25 fields, got ${p.size}" }
        return SiteTemplate(
            id = unb64(p[0]).ifBlank { error("Blank template id") },
            name = unb64(p[1]),
            target = TestTarget.valueOf(p[2]),
            runUpMeters = p[3].toDouble(),
            distanceMeters = p[4].toDouble(),
            decelMeters = p[5].toDouble(),
            prepSeconds = p[6].toInt(),
            windowSeconds = p[7].toInt(),
            cameraId = unb64(p[8]),
            lensLabel = unb64(p[9]),
            videoWidth = p[10].toInt(),
            videoHeight = p[11].toInt(),
            fps = p[12].toInt(),
            direction = RunningDirection.valueOf(p[13]),
            gates = GatePair(
                start = Gate(Point(p[14].toFloat(), p[15].toFloat()), Point(p[16].toFloat(), p[17].toFloat())),
                finish = Gate(Point(p[18].toFloat(), p[19].toFloat()), Point(p[20].toFloat(), p[21].toFloat())),
            ),
            referenceImagePath = if (p[22] == NULL_PATH) null else unb64(p[22]),
            updatedAtEpochMs = p[23].toLong(),
            lastUsedAtEpochMs = p.getOrNull(24)?.toLongOrNull() ?: 0L,
        )
    }

    private fun b64(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun unb64(value: String): String =
        String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
}
