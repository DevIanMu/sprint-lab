package com.sprint.data

import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VideoCreationTimeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val createdEpochMs = LocalDateTime.of(2026, 12, 26, 12, 30, 3)
        .atZone(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
    private val nowMs = createdEpochMs + 86_400_000L

    @Test
    fun `source labels describe every provenance and fallback`() {
        assertEquals("文件头创建时间", videoCreatedAtSourceLabel("mvhd"))
        assertEquals("文件名时间", videoCreatedAtSourceLabel("filename"))
        assertEquals("原文件修改时间", videoCreatedAtSourceLabel("lastModified"))
        assertEquals("导入时间（未识别到创建时间，请核对）", videoCreatedAtSourceLabel("importFallback"))
        assertEquals("未知来源", videoCreatedAtSourceLabel(null))
        assertEquals("未知来源", videoCreatedAtSourceLabel("other"))
    }

    @Test
    fun `last modified seconds and milliseconds are normalized`() {
        assertNull(normalizeLastModifiedToEpochMs(null))
        assertNull(normalizeLastModifiedToEpochMs(0L))
        assertNull(normalizeLastModifiedToEpochMs(-1L))
        assertEquals(1_782_000_000_000L, normalizeLastModifiedToEpochMs(1_782_000_000L))
        assertEquals(1_782_000_000_000L, normalizeLastModifiedToEpochMs(1_782_000_000_000L))
    }

    @Test
    fun `plausibility accepts 2010 through now plus 48 hours`() {
        assertTrue(isPlausibleVideoCreatedAt(1_262_304_000_000L, nowMs))
        assertTrue(isPlausibleVideoCreatedAt(nowMs + 172_800_000L, nowMs))
        assertFalse(isPlausibleVideoCreatedAt(1_262_303_999_999L, nowMs))
        assertFalse(isPlausibleVideoCreatedAt(nowMs + 172_800_001L, nowMs))
    }

    @Test
    fun `filename timestamp supports three layouts anywhere in basename`() {
        val expected = LocalDateTime.of(2026, 12, 26, 12, 30, 3).atZone(zone).toInstant().toEpochMilli()

        assertEquals(expected, parseFilenameTimestampEpochMs("video_20261226_123003.mp4", zone))
        assertEquals(expected, parseFilenameTimestampEpochMs("clip-20261226-123003-final.mp4", zone))
        assertEquals(expected, parseFilenameTimestampEpochMs("DCIM20261226123003.MP4", zone))
    }

    @Test
    fun `filename timestamp rejects invalid dates and digit substrings`() {
        assertNull(parseFilenameTimestampEpochMs("video_20261326_123003.mp4", zone))
        assertNull(parseFilenameTimestampEpochMs("video_20260230_123003.mp4", zone))
        assertNull(parseFilenameTimestampEpochMs("1704067200000.mp4", zone))
        assertNull(parseFilenameTimestampEpochMs("x1202612261230039.mp4", zone))
        assertNull(parseFilenameTimestampEpochMs(null, zone))
    }

    @Test
    fun `creation time resolver follows mvhd filename lastModified then import fallback`() {
        val filenameEpoch = parseFilenameTimestampEpochMs("video_20261226_123003.mp4", zone)
        val lastModifiedEpoch = createdEpochMs + 2_000L

        assertEquals(
            ResolvedVideoCreatedTime(createdEpochMs, "mvhd", false),
            resolveVideoCreatedTime(createdEpochMs, "video_20261226_123003.mp4", lastModifiedEpoch, nowMs, zone),
        )
        assertEquals(
            ResolvedVideoCreatedTime(requireNotNull(filenameEpoch), "filename", false),
            resolveVideoCreatedTime(nowMs + 900_000_000L, "video_20261226_123003.mp4", lastModifiedEpoch, nowMs, zone),
        )
        assertEquals(
            ResolvedVideoCreatedTime(lastModifiedEpoch, "lastModified", false),
            resolveVideoCreatedTime(null, "no-date.mp4", lastModifiedEpoch, nowMs, zone),
        )
        assertEquals(
            ResolvedVideoCreatedTime(lastModifiedEpoch, "lastModified", false),
            resolveVideoCreatedTime(null, "no-date.mp4", lastModifiedEpoch / 1000L, nowMs, zone),
        )
        assertEquals(
            ResolvedVideoCreatedTime(nowMs, "importFallback", true),
            resolveVideoCreatedTime(null, "no-date.mp4", 0L, nowMs, zone),
        )
    }

    @Test
    fun `mvhd version zero is read from moov at file tail after large mdat`() {
        val bytes = box("ftyp", ByteArray(8)) + largeBox("mdat", ByteArray(16)) + box("moov", mvhdVersion0(createdEpochMs))

        assertEquals(createdEpochMs, readMp4CreationTimeEpochMs(bytes, nowMs))
    }

    @Test
    fun `mvhd version one reads unsigned 64 bit creation seconds`() {
        val bytes = box("moov", mvhdVersion1(createdEpochMs)) + box("mdat", ByteArray(4))

        assertEquals(createdEpochMs, readMp4CreationTimeEpochMs(bytes, nowMs))
    }

    @Test
    fun `zero sized moov extends to end of file`() {
        val moov = ByteBuffer.allocate(8)
            .putInt(0)
            .put("moov".toByteArray(Charsets.US_ASCII))
            .array() + mvhdVersion0(createdEpochMs)

        assertEquals(createdEpochMs, readMp4CreationTimeEpochMs(box("ftyp", ByteArray(8)) + moov, nowMs))
    }

    @Test
    fun `file overload reads synthetic mp4 without Android classes`() {
        val file = tempFolder.newFile("sample.mp4")
        file.writeBytes(box("moov", mvhdVersion0(createdEpochMs)))

        assertEquals(createdEpochMs, readMp4CreationTimeEpochMs(file, nowMs))
    }

    @Test
    fun `mvhd rejects zero future corrupt and truncated boxes`() {
        val futureEpochMs = nowMs + 900_000_000L

        assertNull(readMp4CreationTimeEpochMs(box("moov", mvhdVersion0(0L)), nowMs))
        assertNull(readMp4CreationTimeEpochMs(box("moov", mvhdVersion0(futureEpochMs)), nowMs))
        assertNull(readMp4CreationTimeEpochMs(byteArrayOf(0, 0, 0, 4, 109, 111, 111, 118), nowMs))
        assertNull(readMp4CreationTimeEpochMs(box("moov", byteArrayOf(0, 0, 0)), nowMs))
        assertNull(readMp4CreationTimeEpochMs(ByteArray(0), nowMs))
    }

    private fun mvhdVersion0(epochMs: Long): ByteArray {
        val creationSeconds = if (epochMs == 0L) 0L else epochMs / 1000L + MP4_UNIX_OFFSET_SECONDS
        val body = ByteBuffer.allocate(20)
            .putInt(0)
            .putInt(creationSeconds.toInt())
            .putInt(0)
            .putInt(90_000)
            .putInt(1_000_000)
            .array()
        return box("mvhd", body)
    }

    private fun mvhdVersion1(epochMs: Long): ByteArray {
        val creationSeconds = epochMs / 1000L + MP4_UNIX_OFFSET_SECONDS
        val body = ByteBuffer.allocate(32)
            .put(1.toByte())
            .put(byteArrayOf(0, 0, 0))
            .putLong(creationSeconds)
            .putLong(0L)
            .putInt(90_000)
            .putLong(1_000_000L)
            .array()
        return box("mvhd", body)
    }

    private fun box(type: String, body: ByteArray): ByteArray = ByteBuffer.allocate(8 + body.size)
        .putInt(8 + body.size)
        .put(type.toByteArray(Charsets.US_ASCII))
        .put(body)
        .array()

    private fun largeBox(type: String, body: ByteArray): ByteArray = ByteBuffer.allocate(16 + body.size)
        .putInt(1)
        .put(type.toByteArray(Charsets.US_ASCII))
        .putLong(16L + body.size)
        .put(body)
        .array()

    private companion object {
        const val MP4_UNIX_OFFSET_SECONDS = 2_082_844_800L
    }
}
