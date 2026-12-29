package com.sprint.data

import android.content.Context
import java.io.File
import java.nio.file.Files

class VideoStore(
    private val ownedDir: File,
    private val deleteFile: (File) -> Boolean = { file -> file.delete() },
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "videos"))

    fun finalizeVideo(id: String, tempFile: File): File {
        val target = targetFile(id)
        require(tempFile.isFile && tempFile.length() > 0L) { "Temp video must exist and be non-empty" }
        require(!target.exists()) { "Target video already exists: ${target.name}" }
        require(ownedDir.mkdirs() || ownedDir.isDirectory) { "Unable to create video directory" }

        if (!rename(tempFile, target)) {
            require(!target.exists()) { "Target video already exists: ${target.name}" }
            Files.copy(tempFile.toPath(), target.toPath())
            Files.deleteIfExists(tempFile.toPath())
        }
        return target
    }

    fun deleteOwned(id: String): Boolean {
        if (!isSafeId(id)) return false
        val target = targetFile(id)
        return target.isFile && target.delete()
    }

    fun isManagedVideoFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        val ownedCanonical = runCatching { ownedDir.canonicalFile }.getOrNull() ?: return false
        return file.parentFile == ownedCanonical && OWNED_VIDEO_NAME.matches(file.name)
    }

    fun ownedFileExists(path: String?): Boolean {
        val nonNullPath = path ?: return false
        if (!isManagedVideoFile(nonNullPath)) return false
        val file = runCatching { File(nonNullPath).canonicalFile }.getOrNull() ?: return false
        return file.isFile
    }

    fun ownedFiles(): List<File> {
        val canonicalDir = runCatching { ownedDir.canonicalFile }.getOrNull() ?: return emptyList()
        if (!canonicalDir.isDirectory) return emptyList()
        return canonicalDir.listFiles()
            ?.filter {
                it.isFile && OWNED_VIDEO_NAME.matches(it.name) &&
                    runCatching { it.canonicalFile.parentFile == canonicalDir }.getOrDefault(false)
            }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    fun usableSpaceBytes(): Long = runCatching { ownedDir.usableSpace }.getOrDefault(0L)

    fun deleteOwnedFile(path: String?): Boolean {
        val nonNullPath = path ?: return false
        if (!isManagedVideoFile(nonNullPath)) return false
        val file = runCatching { File(nonNullPath).canonicalFile }.getOrNull() ?: return false
        if (!file.exists()) return false
        return deleteFile(file)
    }

    private fun targetFile(id: String): File {
        require(isSafeId(id)) { "Unsafe video id" }
        val canonicalDir = ownedDir.canonicalFile
        val file = File(canonicalDir, "$id.mp4")
        require(file.parentFile == canonicalDir) { "Video id escapes owned directory" }
        return file
    }

    private fun isSafeId(id: String): Boolean = SAFE_ID.matches(id)

    private companion object {
        val SAFE_ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")
        val OWNED_VIDEO_NAME = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}\\.mp4")
    }
}
