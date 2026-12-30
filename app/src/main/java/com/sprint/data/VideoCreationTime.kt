package com.sprint.data

import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale

private const val MP4_UNIX_OFFSET_SECONDS = 2_082_844_800L
private const val MIN_VIDEO_CREATED_AT_EPOCH_MS = 1_262_304_000_000L
private const val MAX_FUTURE_OFFSET_MS = 172_800_000L

data class ResolvedVideoCreatedTime(
    val epochMs: Long,
    val source: String,
    val isFallback: Boolean,
)

fun videoCreatedAtSourceLabel(source: String?): String = when (source) {
    "mvhd" -> "文件头创建时间"
    "filename" -> "文件名时间"
    "lastModified" -> "原文件修改时间"
    "importFallback" -> "导入时间（未识别到创建时间，请核对）"
    else -> "未知来源"
}

fun normalizeLastModifiedToEpochMs(raw: Long?): Long? {
    if (raw == null || raw <= 0L) return null
    return if (raw < 100_000_000_000L) raw * 1000L else raw
}

fun isPlausibleVideoCreatedAt(epochMs: Long, nowMs: Long): Boolean =
    epochMs in MIN_VIDEO_CREATED_AT_EPOCH_MS..(nowMs + MAX_FUTURE_OFFSET_MS)

fun parseFilenameTimestampEpochMs(
    fileName: String?,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Long? {
    val name = fileName?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
    for (pattern in FILENAME_TIMESTAMP_PATTERNS) {
        for (match in pattern.regex.findAll(name)) {
            val parsed = runCatching { LocalDateTime.parse(match.value, pattern.formatter) }.getOrNull()
            if (parsed != null) return parsed.atZone(zoneId).toInstant().toEpochMilli()
        }
    }
    return null
}

fun resolveVideoCreatedTime(
    mvhdEpochMs: Long?,
    fileName: String?,
    safLastModifiedRaw: Long?,
    nowMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): ResolvedVideoCreatedTime {
    if (mvhdEpochMs != null && isPlausibleVideoCreatedAt(mvhdEpochMs, nowMs)) {
        return ResolvedVideoCreatedTime(mvhdEpochMs, "mvhd", isFallback = false)
    }
    val filenameEpochMs = parseFilenameTimestampEpochMs(fileName, zoneId)
    if (filenameEpochMs != null && isPlausibleVideoCreatedAt(filenameEpochMs, nowMs)) {
        return ResolvedVideoCreatedTime(filenameEpochMs, "filename", isFallback = false)
    }
    val lastModifiedEpochMs = normalizeLastModifiedToEpochMs(safLastModifiedRaw)
    if (lastModifiedEpochMs != null && isPlausibleVideoCreatedAt(lastModifiedEpochMs, nowMs)) {
        return ResolvedVideoCreatedTime(lastModifiedEpochMs, "lastModified", isFallback = false)
    }
    return ResolvedVideoCreatedTime(nowMs, "importFallback", isFallback = true)
}

fun readMp4CreationTimeEpochMs(
    file: File,
    nowMs: Long = System.currentTimeMillis(),
): Long? = try {
    RandomAccessFile(file, "r").use { randomAccessFile ->
        readMp4CreationTimeEpochMs(RandomAccessFileByteReader(randomAccessFile), nowMs)
    }
} catch (_: Exception) {
    null
}

fun readMp4CreationTimeEpochMs(
    bytes: ByteArray,
    nowMs: Long = System.currentTimeMillis(),
): Long? = try {
    readMp4CreationTimeEpochMs(ByteArrayByteReader(bytes), nowMs)
} catch (_: Exception) {
    null
}

private fun readMp4CreationTimeEpochMs(reader: SeekableByteReader, nowMs: Long): Long? {
    var position = 0L
    while (position < reader.size) {
        val box = readBox(reader, position, reader.size) ?: return null
        if (box.type == "moov") return readMvhdCreationTime(reader, box, nowMs)
        if (box.nextPosition <= position) return null
        position = box.nextPosition
    }
    return null
}

private fun readMvhdCreationTime(reader: SeekableByteReader, moov: Mp4Box, nowMs: Long): Long? {
    var position = moov.bodyStart
    while (position < moov.bodyEnd) {
        val box = readBox(reader, position, moov.bodyEnd) ?: return null
        if (box.type == "mvhd") {
            val bodySize = box.bodyEnd - box.bodyStart
            val version = reader.read(box.bodyStart, 1)?.get(0)?.toInt()?.and(0xFF) ?: return null
            val creationSeconds = when (version) {
                0 -> {
                    if (bodySize < 20L) return null
                    reader.read(box.bodyStart + 4L, 4)?.let { readUnsignedInt(it, 0) } ?: return null
                }
                1 -> {
                    if (bodySize < 32L) return null
                    reader.read(box.bodyStart + 4L, 8)?.let { readSignedLong(it, 0) } ?: return null
                }
                else -> return null
            }
            if (creationSeconds < 0L) return null
            val unixSeconds = creationSeconds - MP4_UNIX_OFFSET_SECONDS
            val latestUnixSeconds = (nowMs + MAX_FUTURE_OFFSET_MS) / 1000L
            if (unixSeconds !in MIN_VIDEO_CREATED_AT_EPOCH_MS / 1000L..latestUnixSeconds) return null
            return unixSeconds * 1000L
        }
        if (box.nextPosition <= position) return null
        position = box.nextPosition
    }
    return null
}

private fun readBox(reader: SeekableByteReader, start: Long, limit: Long): Mp4Box? {
    if (start < 0L || limit > reader.size || start > limit || limit - start < 8L) return null
    val header = reader.read(start, 8) ?: return null
    val size32 = readUnsignedInt(header, 0)
    val type = String(header, 4, 4, Charsets.US_ASCII)
    var headerSize = 8L
    var boxSize = size32
    if (size32 == 1L) {
        val largeHeader = reader.read(start, 16) ?: return null
        headerSize = 16L
        boxSize = readSignedLong(largeHeader, 8)
    } else if (size32 == 0L) {
        boxSize = limit - start
    }
    if (boxSize < headerSize || boxSize > limit - start) return null
    val end = start + boxSize
    return Mp4Box(
        type = type,
        bodyStart = start + headerSize,
        bodyEnd = end,
        nextPosition = end,
    )
}

private fun readUnsignedInt(bytes: ByteArray, offset: Int): Long =
    ((bytes[offset].toLong() and 0xFFL) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
        (bytes[offset + 3].toLong() and 0xFFL)

private fun readSignedLong(bytes: ByteArray, offset: Int): Long {
    var value = 0L
    for (index in offset until offset + 8) {
        value = (value shl 8) or (bytes[index].toLong() and 0xFFL)
    }
    return value
}

private interface SeekableByteReader {
    val size: Long
    fun read(position: Long, length: Int): ByteArray?
}

private class RandomAccessFileByteReader(
    private val file: RandomAccessFile,
) : SeekableByteReader {
    override val size: Long = file.length()

    override fun read(position: Long, length: Int): ByteArray? {
        if (position < 0L || length < 0 || position > size - length) return null
        val bytes = ByteArray(length)
        file.seek(position)
        file.readFully(bytes)
        return bytes
    }
}

private class ByteArrayByteReader(
    private val bytes: ByteArray,
) : SeekableByteReader {
    override val size: Long = bytes.size.toLong()

    override fun read(position: Long, length: Int): ByteArray? {
        if (position < 0L || length < 0 || position > size - length) return null
        val start = position.toInt()
        return bytes.copyOfRange(start, start + length)
    }
}

private data class Mp4Box(
    val type: String,
    val bodyStart: Long,
    val bodyEnd: Long,
    val nextPosition: Long,
)

private data class FilenameTimestampPattern(
    val regex: Regex,
    val formatter: DateTimeFormatter,
)

private val FILENAME_TIMESTAMP_PATTERNS = listOf("_", "-", "").map { separator ->
    FilenameTimestampPattern(
        regex = Regex("(?<!\\d)\\d{8}$separator\\d{6}(?!\\d)"),
        formatter = DateTimeFormatterBuilder()
            .appendPattern("uuuuMMdd${separator}HHmmss")
            .toFormatter(Locale.US)
            .withResolverStyle(ResolverStyle.STRICT),
    )
}
