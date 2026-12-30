package com.sprint.data

import com.sprint.core.measurement.TestTarget
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDuplicateMatcherTest {
    private fun confirmed(
        id: String,
        videoDeleted: Boolean = false,
        videoCreatedAt: Long? = 1_700_000_000_000L,
        sourceName: String? = "run.mp4",
        updatedAt: Long = 0L,
        createdAt: Long = 1_700_000_000_000L,
        status: String = RecordStatus.CONFIRMED,
    ): RecordEntity {
        val snap = buildInitialImportedSnapshot(
            selectedTemplate = null,
            displayName = sourceName ?: "fallback.mp4",
            measuredFps = 30.0,
            nominalFps = 30.0,
            durationUs = 1_000_000L,
            videoWidth = 1920,
            videoHeight = 1080,
            resolvedTime = ResolvedVideoCreatedTime(videoCreatedAt ?: 1_700_000_000_000L, "mvhd", false),
            nowMs = 1_700_000_000_000L,
        ).copy(sourceVideoName = sourceName, videoCreatedAtEpochMs = videoCreatedAt)
        return RecordEntity(
            id = id,
            status = status,
            createdAtEpochMs = createdAt,
            target = TestTarget.MaxSpeed.name,
            runUpCm = 3000,
            distanceMm = 5000,
            videoUri = "/videos/$id.mp4",
            startUs = 1_000_000L,
            finishUs = 1_500_000L,
            speedMps = 10.0,
            reviewed = true,
            candidateCount = 1,
            configSnapshotJson = DraftConfigSnapshotCodec.encode(snap),
            videoDeleted = videoDeleted,
            updatedAtEpochMs = updatedAt,
        )
    }

    @Test
    fun `sha256OfFile hashes bytes and VideoSha256Cache invalidates when file changes`() {
        val dir = Files.createTempDirectory("sha256-test").toFile()
        try {
            val file = File(dir, "sample.mp4")
            file.writeBytes("abc".toByteArray(Charsets.UTF_8))
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256OfFile(file))
            val cache = VideoSha256Cache()
            val first = cache.sha256ForFile(file)
            assertEquals(sha256OfFile(file), first)
            file.writeBytes("abcd".toByteArray(Charsets.UTF_8))
            assertNotEqualsValue(first, cache.sha256ForFile(file))
            assertNull(cache.sha256ForFile(File(dir, "missing.mp4")))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun assertNotEqualsValue(a: String?, b: String?) = org.junit.Assert.assertNotEquals(a, b)

    @Test
    fun `exact sha256 match ignores filename and hex case and prefers available file`() {
        val deleted = confirmed("deleted", videoDeleted = true, videoCreatedAt = 999L, sourceName = "same.mp4")
        val available = confirmed("available", videoDeleted = false)
        val candidates = listOf(
            ExistingVideoCandidate(deleted, null, false),
            ExistingVideoCandidate(available, "ABCD1234", true),
        )
        val match = VideoDuplicateMatcher.findMatchingConfirmedRecord("abcd1234", 999L, "same.mp4", candidates)
        assertEquals("available", match?.id)
    }

    @Test
    fun `different hash on available candidate never falls back to metadata`() {
        val available = confirmed("available", videoDeleted = false, videoCreatedAt = 999L, sourceName = "same.mp4")
        val match = VideoDuplicateMatcher.findMatchingConfirmedRecord(
            "ffff",
            999L,
            "same.mp4",
            listOf(ExistingVideoCandidate(available, "1111", true)),
        )
        assertNull(match)
    }

    @Test
    fun `fallback for deleted video matches mvhd timestamp plus source name only`() {
        val deleted = confirmed("deleted", videoDeleted = true, videoCreatedAt = 555_000L, sourceName = "track.mp4")
        val candidates = listOf(ExistingVideoCandidate(deleted, null, false))
        assertEquals(
            "deleted",
            VideoDuplicateMatcher.findMatchingConfirmedRecord("any-hash", 555_000L, "track.mp4", candidates)?.id,
        )
        assertNull(VideoDuplicateMatcher.findMatchingConfirmedRecord("any-hash", 555_001L, "track.mp4", candidates))
        assertNull(VideoDuplicateMatcher.findMatchingConfirmedRecord("any-hash", 555_000L, "other.mp4", candidates))
    }

    @Test
    fun `unconfirmed rows are ignored and multiple matches pick newest`() {
        val older = confirmed("older", videoDeleted = true, updatedAt = 10L)
        val newer = confirmed("newer", videoDeleted = true, updatedAt = 20L)
        val draftRow = confirmed("draft", videoDeleted = false, updatedAt = 99L, status = RecordStatus.INCOMPLETE)
        val candidates = listOf(
            ExistingVideoCandidate(draftRow, "hash", true),
            ExistingVideoCandidate(older, "hash", true),
            ExistingVideoCandidate(newer, "hash", true),
        )
        assertEquals("newer", VideoDuplicateMatcher.findMatchingConfirmedRecord("hash", 1L, "run.mp4", candidates)?.id)
        assertTrue(VideoDuplicateMatcher.findMatchingConfirmedRecord("missing", 1L, "run.mp4", candidates) == null)
    }
}
