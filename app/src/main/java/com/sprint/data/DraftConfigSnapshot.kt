package com.sprint.data

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.ui.analysis.validateGateCalibrationForSave
import kotlin.math.roundToInt

data class DraftConfigSnapshot(
    val siteId: String,
    val prepSeconds: Int,
    val windowSeconds: Int,
    val fps: Int?,
    val reason: String,
    val target: TestTarget? = null,
    val runUpMeters: Double? = null,
    val distanceMeters: Double? = null,
    val direction: RunningDirection? = null,
    val gates: GatePair? = null,
    val runUpCm: Int? = null,
    val distanceMm: Int? = null,
    val gatesVerified: Boolean = gates != null,
    val updatedAtEpochMs: Long = 0L,
    val siteName: String? = null,
    val decelMeters: Double? = null,
    val lensLabel: String? = null,
    val cameraId: String? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val actualFps: Double? = null,
    val selectedTrackId: Long? = null,
    val qualityWarnings: List<String> = emptyList(),
    val videoCreatedAtEpochMs: Long? = null,
    val videoCreatedAtSource: String? = null,
    val sourceVideoName: String? = null,
    val videoDurationUs: Long? = null,
    val nominalFps: Double? = null,
    val gateAnchorMethod: String? = null,
    val gateAnchorFrameTimestampsUs: List<Long>? = null,
)

object DraftConfigSnapshotCodec {
    fun encode(snapshot: DraftConfigSnapshot): String {
        val map = linkedMapOf<String, Any?>(
            "siteId" to snapshot.siteId,
            "prep" to snapshot.prepSeconds,
            "window" to snapshot.windowSeconds,
            "fps" to snapshot.fps,
            "reason" to snapshot.reason,
            "target" to snapshot.target?.name,
            "runUpMeters" to snapshot.runUpMeters,
            "distanceMeters" to snapshot.distanceMeters,
            "direction" to snapshot.direction?.name,
            "runUpCm" to snapshot.runUpCm,
            "distanceMm" to snapshot.distanceMm,
            "gatesVerified" to snapshot.gatesVerified,
            "updatedAtEpochMs" to snapshot.updatedAtEpochMs,
            "siteName" to snapshot.siteName,
            "decelMeters" to snapshot.decelMeters,
            "lensLabel" to snapshot.lensLabel,
            "cameraId" to snapshot.cameraId,
            "videoWidth" to snapshot.videoWidth,
            "videoHeight" to snapshot.videoHeight,
            "actualFps" to snapshot.actualFps,
            "selectedTrackId" to snapshot.selectedTrackId,
            "qualityWarnings" to snapshot.qualityWarnings,
            "videoCreatedAtEpochMs" to snapshot.videoCreatedAtEpochMs,
            "videoCreatedAtSource" to snapshot.videoCreatedAtSource,
            "sourceVideoName" to snapshot.sourceVideoName,
            "videoDurationUs" to snapshot.videoDurationUs,
            "nominalFps" to snapshot.nominalFps,
            "gateAnchorMethod" to snapshot.gateAnchorMethod,
            "gateAnchorFrameTimestampsUs" to snapshot.gateAnchorFrameTimestampsUs,
            "gates" to snapshot.gates?.let { g ->
                listOf(g.start.a.x, g.start.a.y, g.start.b.x, g.start.b.y, g.finish.a.x, g.finish.a.y, g.finish.b.x, g.finish.b.y)
            },
        )
        return encodeJsonObject(map)
    }

    fun decode(json: String?): DraftConfigSnapshot? {
        if (json.isNullOrBlank()) return null
        val map = parseJsonObject(json) ?: return null
        val siteId = map["siteId"] as? String ?: ""
        val gates = (map["gates"] as? List<*>)?.let { list ->
            val floats = list.mapNotNull { (it as? Number)?.toFloat() }
            if (floats.size == 8) {
                GatePair(
                    start = Gate(Point(floats[0], floats[1]), Point(floats[2], floats[3])),
                    finish = Gate(Point(floats[4], floats[5]), Point(floats[6], floats[7])),
                )
            } else {
                null
            }
        }
        return DraftConfigSnapshot(
            siteId = siteId,
            prepSeconds = (map["prep"] as? Number)?.toInt() ?: 60,
            windowSeconds = (map["window"] as? Number)?.toInt() ?: 60,
            fps = (map["fps"] as? Number)?.toInt(),
            reason = (map["reason"] as? String) ?: "",
            target = (map["target"] as? String)?.let { runCatching { TestTarget.valueOf(it) }.getOrNull() },
            runUpMeters = (map["runUpMeters"] as? Number)?.toDouble(),
            distanceMeters = (map["distanceMeters"] as? Number)?.toDouble(),
            direction = (map["direction"] as? String)?.let { runCatching { RunningDirection.valueOf(it) }.getOrNull() },
            gates = gates,
            runUpCm = (map["runUpCm"] as? Number)?.toInt(),
            distanceMm = (map["distanceMm"] as? Number)?.toInt(),
            gatesVerified = gates != null && ((map["gatesVerified"] as? Boolean) ?: (gates != null)),
            updatedAtEpochMs = (map["updatedAtEpochMs"] as? Number)?.toLong() ?: 0L,
            siteName = map["siteName"] as? String,
            decelMeters = (map["decelMeters"] as? Number)?.toDouble(),
            lensLabel = map["lensLabel"] as? String,
            cameraId = map["cameraId"] as? String,
            videoWidth = (map["videoWidth"] as? Number)?.toInt(),
            videoHeight = (map["videoHeight"] as? Number)?.toInt(),
            actualFps = (map["actualFps"] as? Number)?.toDouble(),
            selectedTrackId = (map["selectedTrackId"] as? Number)?.toLong(),
            qualityWarnings = (map["qualityWarnings"] as? List<*>)?.mapNotNull { it as? String }?.distinct().orEmpty(),
            videoCreatedAtEpochMs = (map["videoCreatedAtEpochMs"] as? Number)?.toLong(),
            videoCreatedAtSource = map["videoCreatedAtSource"] as? String,
            sourceVideoName = map["sourceVideoName"] as? String,
            videoDurationUs = (map["videoDurationUs"] as? Number)?.toLong(),
            nominalFps = (map["nominalFps"] as? Number)?.toDouble(),
            gateAnchorMethod = map["gateAnchorMethod"] as? String,
            gateAnchorFrameTimestampsUs = (map["gateAnchorFrameTimestampsUs"] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() },
        )
    }
}

data class ResolvedDraftMeasurement(
    val protocol: ProtocolKey,
    val distanceM: Double,
    val runUpMeters: Double,
    val target: TestTarget,
    val runUpCm: Int,
    val distanceMm: Int,
    val gates: GatePair,
    val direction: RunningDirection,
    val site: SiteTemplate?,
    val configSnapshotJson: String,
    val gateSourceNote: String?,
    val gatesVerified: Boolean = false,
)

fun resolveDraftMeasurement(
    draft: RecordEntity?,
    templates: List<SiteTemplate>,
    fallbackSite: SiteTemplate?,
    sidecarConfigJson: String? = null,
    siteIdHint: String? = null,
): ResolvedDraftMeasurement? {
    val dbSnapshot = DraftConfigSnapshotCodec.decode(draft?.configSnapshotJson)
    val sidecarSnapshot = DraftConfigSnapshotCodec.decode(sidecarConfigJson)
    val primarySnapshot = selectLatestSnapshot(dbSnapshot, sidecarSnapshot)

    val site = templates.firstOrNull { it.id == siteIdHint }
        ?: templates.firstOrNull { it.id == primarySnapshot?.siteId }
        ?: fallbackSite

    val runUpCm = draft?.runUpCm
        ?: primarySnapshot?.runUpCm
        ?: primarySnapshot?.runUpMeters?.let { (it * 100.0).roundToInt() }
        ?: site?.let { (it.runUpMeters * 100.0).roundToInt() }
        ?: return null
    val distanceMm = draft?.distanceMm
        ?: primarySnapshot?.distanceMm
        ?: primarySnapshot?.distanceMeters?.let { (it * 1000.0).roundToInt() }
        ?: site?.let { (it.distanceMeters * 1000.0).roundToInt() }
        ?: return null
    if (runUpCm < 0 || distanceMm <= 0) return null

    val target = draft?.target?.let { runCatching { TestTarget.valueOf(it) }.getOrNull() }
        ?: primarySnapshot?.target
        ?: site?.target
        ?: TestTarget.MaxSpeed
    val direction = primarySnapshot?.direction ?: site?.direction ?: RunningDirection.LeftToRight

    val snapshotGates = primarySnapshot?.gates
    val gates = snapshotGates ?: site?.gates ?: return null
    val gatesVerified = snapshotGates != null && primarySnapshot?.gatesVerified == true
    val gateSourceNote = when {
        gatesVerified -> "门线来自本次录像持久化门线快照（revision ${primarySnapshot?.updatedAtEpochMs ?: 0L}）"
        primarySnapshot?.gates != null -> "草稿快照门线未标记确认，仅作设置占位；须在真实帧标定确认"
        else -> "缺少本次录像门线快照，当前门线仅为模板设置占位；禁止据此直接确认成绩，请在真实帧标定后重跑"
    }

    val canonical = DraftConfigSnapshot(
        siteId = primarySnapshot?.siteId ?: site?.id ?: siteIdHint.orEmpty(),
        prepSeconds = primarySnapshot?.prepSeconds ?: site?.prepSeconds ?: 60,
        windowSeconds = primarySnapshot?.windowSeconds ?: site?.windowSeconds ?: 60,
        fps = primarySnapshot?.fps ?: site?.fps,
        reason = primarySnapshot?.reason ?: "DraftSnapshot",
        target = target,
        runUpMeters = runUpCm / 100.0,
        distanceMeters = distanceMm / 1000.0,
        direction = direction,
        gates = gates,
        runUpCm = runUpCm,
        distanceMm = distanceMm,
        gatesVerified = gatesVerified,
        updatedAtEpochMs = primarySnapshot?.updatedAtEpochMs ?: 0L,
        siteName = primarySnapshot?.siteName ?: site?.name,
        decelMeters = primarySnapshot?.decelMeters ?: site?.decelMeters,
        lensLabel = primarySnapshot?.lensLabel ?: site?.lensLabel,
        cameraId = primarySnapshot?.cameraId ?: site?.cameraId,
        videoWidth = primarySnapshot?.videoWidth ?: site?.videoWidth,
        videoHeight = primarySnapshot?.videoHeight ?: site?.videoHeight,
        actualFps = primarySnapshot?.actualFps ?: site?.fps?.toDouble(),
        selectedTrackId = primarySnapshot?.selectedTrackId,
        qualityWarnings = primarySnapshot?.qualityWarnings.orEmpty(),
        videoCreatedAtEpochMs = primarySnapshot?.videoCreatedAtEpochMs,
        videoCreatedAtSource = primarySnapshot?.videoCreatedAtSource,
        sourceVideoName = primarySnapshot?.sourceVideoName,
        videoDurationUs = primarySnapshot?.videoDurationUs,
        nominalFps = primarySnapshot?.nominalFps,
        gateAnchorMethod = primarySnapshot?.gateAnchorMethod,
        gateAnchorFrameTimestampsUs = primarySnapshot?.gateAnchorFrameTimestampsUs,
    )
    return ResolvedDraftMeasurement(
        protocol = ProtocolKey(target, runUpCm, distanceMm),
        distanceM = distanceMm / 1000.0,
        runUpMeters = runUpCm / 100.0,
        target = target,
        runUpCm = runUpCm,
        distanceMm = distanceMm,
        gates = gates,
        direction = direction,
        site = site,
        configSnapshotJson = DraftConfigSnapshotCodec.encode(canonical),
        gateSourceNote = gateSourceNote,
        gatesVerified = gatesVerified,
    )
}

private fun selectLatestSnapshot(
    dbSnapshot: DraftConfigSnapshot?,
    sidecarSnapshot: DraftConfigSnapshot?,
): DraftConfigSnapshot? {
    if (dbSnapshot == null) return sidecarSnapshot
    if (sidecarSnapshot == null) return dbSnapshot
    if (sidecarSnapshot.updatedAtEpochMs != dbSnapshot.updatedAtEpochMs) {
        return if (sidecarSnapshot.updatedAtEpochMs > dbSnapshot.updatedAtEpochMs) sidecarSnapshot else dbSnapshot
    }
    if (sidecarSnapshot.gatesVerified != dbSnapshot.gatesVerified) {
        return if (sidecarSnapshot.gatesVerified) sidecarSnapshot else dbSnapshot
    }
    return dbSnapshot
}

fun resolvedMeasurementFromSnapshotJson(json: String, site: SiteTemplate? = null): ResolvedDraftMeasurement? {
    val snapshot = DraftConfigSnapshotCodec.decode(json) ?: return null
    val gates = snapshot.gates ?: return null
    val runUpCm = snapshot.runUpCm
        ?: snapshot.runUpMeters?.let { (it * 100.0).roundToInt() }
        ?: return null
    val distanceMm = snapshot.distanceMm
        ?: snapshot.distanceMeters?.let { (it * 1000.0).roundToInt() }
        ?: return null
    if (runUpCm < 0 || distanceMm <= 0) return null
    val target = snapshot.target ?: TestTarget.MaxSpeed
    val gatesVerified = snapshot.gatesVerified
    val canonical = snapshot.copy(
        runUpCm = runUpCm,
        distanceMm = distanceMm,
        runUpMeters = runUpCm / 100.0,
        distanceMeters = distanceMm / 1000.0,
        target = target,
        gatesVerified = gatesVerified,
        updatedAtEpochMs = snapshot.updatedAtEpochMs,
    )
    return ResolvedDraftMeasurement(
        protocol = ProtocolKey(target, runUpCm, distanceMm),
        distanceM = distanceMm / 1000.0,
        runUpMeters = runUpCm / 100.0,
        target = target,
        runUpCm = runUpCm,
        distanceMm = distanceMm,
        gates = gates,
        direction = snapshot.direction ?: RunningDirection.LeftToRight,
        site = site,
        configSnapshotJson = DraftConfigSnapshotCodec.encode(canonical),
        gateSourceNote = if (gatesVerified) "冻结的本次测量配置快照" else "冻结配置快照（门线未验证，仅占位）",
        gatesVerified = gatesVerified,
    )
}

fun applyGateCalibrationToMeasurement(
    base: ResolvedDraftMeasurement,
    newGates: GatePair,
    frameLoaded: Boolean,
    nowEpochMs: Long = System.currentTimeMillis(),
): ResolvedDraftMeasurement? {
    val check = validateGateCalibrationForSave(
        frameLoaded = frameLoaded,
        gates = newGates,
        direction = base.direction,
    )
    if (!check.allowed) return null

    val previous = DraftConfigSnapshotCodec.decode(base.configSnapshotJson)
    val revision = maxOf(nowEpochMs, previous?.updatedAtEpochMs ?: 0L) + 1L
    val updatedSnapshot = DraftConfigSnapshot(
        siteId = previous?.siteId ?: base.site?.id.orEmpty(),
        prepSeconds = previous?.prepSeconds ?: base.site?.prepSeconds ?: 60,
        windowSeconds = previous?.windowSeconds ?: base.site?.windowSeconds ?: 60,
        fps = previous?.fps ?: base.site?.fps,
        reason = previous?.reason ?: "ManualGateCalibration",
        target = base.target,
        runUpMeters = base.runUpMeters,
        distanceMeters = base.distanceM,
        direction = base.direction,
        gates = newGates,
        runUpCm = base.runUpCm,
        distanceMm = base.distanceMm,
        gatesVerified = true,
        updatedAtEpochMs = revision,
        siteName = previous?.siteName ?: base.site?.name,
        decelMeters = previous?.decelMeters ?: base.site?.decelMeters,
        lensLabel = previous?.lensLabel ?: base.site?.lensLabel,
        cameraId = previous?.cameraId ?: base.site?.cameraId,
        videoWidth = previous?.videoWidth ?: base.site?.videoWidth,
        videoHeight = previous?.videoHeight ?: base.site?.videoHeight,
        actualFps = previous?.actualFps ?: base.site?.fps?.toDouble(),
        selectedTrackId = previous?.selectedTrackId,
        qualityWarnings = previous?.qualityWarnings.orEmpty(),
        videoCreatedAtEpochMs = previous?.videoCreatedAtEpochMs,
        videoCreatedAtSource = previous?.videoCreatedAtSource,
        sourceVideoName = previous?.sourceVideoName,
        videoDurationUs = previous?.videoDurationUs,
        nominalFps = previous?.nominalFps,
        gateAnchorMethod = previous?.gateAnchorMethod,
        gateAnchorFrameTimestampsUs = previous?.gateAnchorFrameTimestampsUs,
    )
    return base.copy(
        gates = newGates,
        gatesVerified = true,
        configSnapshotJson = DraftConfigSnapshotCodec.encode(updatedSnapshot),
        gateSourceNote = "本次真实视频帧人工标定并持久化的门线快照",
    )
}

private fun encodeJsonObject(map: Map<String, Any?>): String =
    map.entries.joinToString(",", prefix = "{", postfix = "}") { (k, v) ->
        "${jsonString(k)}:${encodeJsonValue(v)}"
    }

private fun encodeJsonValue(value: Any?): String = when (value) {
    null -> "null"
    is String -> jsonString(value)
    is Boolean -> value.toString()
    is Int -> value.toString()
    is Long -> value.toString()
    is Float -> if (value.isFinite()) value.toString() else "null"
    is Double -> if (value.isFinite()) value.toString() else "null"
    is List<*> -> value.joinToString(",", prefix = "[", postfix = "]", transform = ::encodeJsonValue)
    else -> jsonString(value.toString())
}

private fun jsonString(value: String): String = buildString {
    append('"')
    value.forEach { ch ->
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append(String.format(java.util.Locale.US, "\\u%04x", ch.code)) else append(ch)
        }
    }
    append('"')
}

private class MiniJsonReader(private val text: String) {
    private var pos = 0

    fun parseObject(): Map<String, Any?>? {
        skipWhitespace()
        if (pos >= text.length || text[pos] != '{') return null
        val result = readValue() as? Map<String, Any?> ?: return null
        skipWhitespace()
        return if (pos == text.length) result else null
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }

    private fun readValue(): Any? {
        skipWhitespace()
        require(pos < text.length) { "Unexpected end of JSON" }
        return when (val c = text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> readNumber(c)
        }
    }

    private fun readObject(): Map<String, Any?> {
        pos++
        val map = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (pos < text.length && text[pos] == '}') { pos++; return map }
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            require(pos < text.length && text[pos] == ':') { "Expected ':'" }
            pos++
            map[key] = readValue()
            skipWhitespace()
            when {
                pos < text.length && text[pos] == ',' -> pos++
                pos < text.length && text[pos] == '}' -> { pos++; return map }
                else -> throw IllegalArgumentException("Expected ',' or '}'")
            }
        }
    }

    private fun readArray(): List<Any?> {
        pos++
        val list = mutableListOf<Any?>()
        skipWhitespace()
        if (pos < text.length && text[pos] == ']') { pos++; return list }
        while (true) {
            list.add(readValue())
            skipWhitespace()
            when {
                pos < text.length && text[pos] == ',' -> pos++
                pos < text.length && text[pos] == ']' -> { pos++; return list }
                else -> throw IllegalArgumentException("Expected ',' or ']'")
            }
        }
    }

    private fun readString(): String {
        require(pos < text.length && text[pos] == '"') { "Expected string" }
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val c = text[pos++]
            if (c == '"') return sb.toString()
            if (c == '\\') {
                require(pos < text.length) { "Bad escape" }
                when (val esc = text[pos++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        val hex = text.substring(pos, pos + 4)
                        sb.append(hex.toInt(16).toChar())
                        pos += 4
                    }
                    else -> throw IllegalArgumentException("Unknown escape $esc")
                }
            } else {
                sb.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun readNumber(first: Char): Double {
        val start = pos
        if (first == '-') pos++
        while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
        return text.substring(start, pos).toDouble()
    }

    private fun expect(word: String) {
        require(text.startsWith(word, pos)) { "Expected $word" }
        pos += word.length
    }
}

private fun parseJsonObject(json: String): Map<String, Any?>? =
    runCatching { MiniJsonReader(json).parseObject() }.getOrNull()
