package com.sprint.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

interface DraftMeasurementConfigStore {
    fun read(id: String): String?
    fun write(id: String, json: String): Boolean
    fun delete(id: String): Boolean = false
}

class FileDraftMeasurementConfigStore internal constructor(
    private val dir: File,
    private val moveReplace: (File, File) -> Unit,
) : DraftMeasurementConfigStore {
    constructor(dir: File) : this(dir, defaultMoveReplace)

    constructor(context: Context) : this(File(context.applicationContext.filesDir, "draft_configs"))

    private fun perIdLock(id: String): Any {
        val dirKey = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        return idLocks.computeIfAbsent("$dirKey|$id") { Any() }
    }

    override fun read(id: String): String? {
        if (!SAFE_ID.matches(id)) return null
        return synchronized(perIdLock(id)) {
            val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return@synchronized null
            val file = File(canonicalDir, "$id.json")
            if (!file.isFile || file.parentFile != canonicalDir) return@synchronized null
            runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        }
    }

    override fun write(id: String, json: String): Boolean {
        if (!SAFE_ID.matches(id) || json.isBlank()) return false
        return synchronized(perIdLock(id)) {
            var tmpPath: Path? = null
            try {
                val canonicalDir = dir.canonicalFile
                val targetFile = File(canonicalDir, "$id.json")
                if (targetFile.parentFile != canonicalDir) return@synchronized false
                if (!canonicalDir.isDirectory && !canonicalDir.mkdirs()) return@synchronized false
                val dirPath = canonicalDir.toPath()
                tmpPath = Files.createTempFile(dirPath, "$id-", ".tmp")
                FileOutputStream(tmpPath.toFile()).use { fos ->
                    fos.write(json.toByteArray(Charsets.UTF_8))
                    fos.fd.sync()
                }
                moveReplace(tmpPath.toFile(), targetFile)
                tmpPath = null
                true
            } catch (_: Throwable) {
                false
            } finally {
                tmpPath?.let { path -> runCatching { Files.deleteIfExists(path) } }
            }
        }
    }

    override fun delete(id: String): Boolean {
        if (!SAFE_ID.matches(id)) return false
        return synchronized(perIdLock(id)) {
            val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return@synchronized false
            val file = File(canonicalDir, "$id.json")
            if (file.parentFile != canonicalDir) return@synchronized false
            if (!file.exists()) return@synchronized true
            runCatching { file.delete() }.getOrDefault(false) || !file.exists()
        }
    }

    companion object {
        internal val SAFE_ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")
        private val idLocks = ConcurrentHashMap<String, Any>()

        internal val defaultMoveReplace: (File, File) -> Unit = { from, to ->
            try {
                Files.move(
                    from.toPath(),
                    to.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    from.toPath(),
                    to.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }
    }
}
