package com.sprint.data

import java.io.File
import java.security.MessageDigest

fun sha256OfFile(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered(64 * 1024).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { String.format(java.util.Locale.US, "%02x", it) }
}

data class ExistingVideoCandidate(
    val record: RecordEntity,
    val availableVideoSha256: String?,
    val videoFileAvailable: Boolean,
)

object VideoDuplicateMatcher {
    fun findMatchingConfirmedRecord(
        stagedSha256: String,
        stagedCreatedEpochMs: Long,
        stagedDisplayName: String,
        candidates: List<ExistingVideoCandidate>,
    ): RecordEntity? {
        val confirmed = candidates.filter { it.record.status == RecordStatus.CONFIRMED }
        val byHash = confirmed.filter { candidate ->
            candidate.videoFileAvailable &&
                !candidate.availableVideoSha256.isNullOrBlank() &&
                candidate.availableVideoSha256.equals(stagedSha256, ignoreCase = true)
        }
        val pool = byHash.ifEmpty {
            confirmed.filter { candidate ->
                !candidate.videoFileAvailable &&
                    fallbackMetadataMatches(candidate.record, stagedCreatedEpochMs, stagedDisplayName)
            }
        }
        return pool.sortedWith(
            compareByDescending<ExistingVideoCandidate> { it.videoFileAvailable }
                .thenByDescending { maxOf(it.record.updatedAtEpochMs, it.record.createdAtEpochMs) }
                .thenBy { it.record.id },
        ).firstOrNull()?.record
    }

    private fun fallbackMetadataMatches(
        record: RecordEntity,
        stagedCreatedEpochMs: Long,
        stagedDisplayName: String,
    ): Boolean {
        val snapshot = DraftConfigSnapshotCodec.decode(record.configSnapshotJson) ?: return false
        val knownCreated = snapshot.videoCreatedAtEpochMs ?: record.createdAtEpochMs
        val knownName = snapshot.sourceVideoName?.takeIf { it.isNotBlank() } ?: return false
        return knownCreated == stagedCreatedEpochMs && knownName == stagedDisplayName
    }
}

class VideoSha256Cache(private val maxEntries: Int = 32) {
    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > maxEntries
    }

    fun sha256ForFile(file: File): String? = runCatching {
        if (!file.isFile) return null
        val canonical = file.canonicalPath
        val key = "$canonical|${file.length()}|${file.lastModified()}"
        synchronized(cache) {
            cache[key]?.let { return it }
        }
        val hash = sha256OfFile(file)
        synchronized(cache) {
            cache.keys.filter { it.startsWith("$canonical|") && it != key }.toList().forEach { cache.remove(it) }
            cache[key] = hash
        }
        hash
    }.getOrNull()
}
