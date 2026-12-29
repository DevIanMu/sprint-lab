package com.sprint.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DraftConfigStoreAtomicTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `move failure preserves exact previous JSON and cleans temp file`() {
        val dir = tempFolder.newFolder("cfg")
        val healthy = FileDraftMeasurementConfigStore(dir)
        assertTrue(healthy.write("draft-1", "{\"v\":1,\"tag\":\"original\"}"))

        var failNow = false
        val store = FileDraftMeasurementConfigStore(dir) { from, to ->
            if (failNow) throw IOException("injected atomic move failure")
            from.renameTo(to)
        }

        failNow = true
        val ok = store.write("draft-1", "{\"v\":2,\"tag\":\"newer\"}")
        assertFalse(ok)
        assertEquals("{\"v\":1,\"tag\":\"original\"}", healthy.read("draft-1"))
        assertTrue(File(dir, "draft-1.json").isFile)
        val leftovers = dir.listFiles().orEmpty().filter { it.name != "draft-1.json" }
        assertEquals("no leftover tmp files allowed: ${leftovers.map { it.name }}", 0, leftovers.size)
    }

    @Test
    fun `untrusted move hook cannot delete target first on failure`() {
        val dir = tempFolder.newFolder("cfg2")
        val store = FileDraftMeasurementConfigStore(dir, moveReplace = { from, to ->
            from.copyTo(to, overwrite = false)
            from.delete()
        })
        assertTrue(store.write("k", "v1"))
        assertEquals("v1", store.read("k"))

        val observedTargetAtMove = mutableListOf<String?>()
        val badStore = FileDraftMeasurementConfigStore(dir) { from, to ->
            observedTargetAtMove += if (to.exists()) to.readText() else null
            throw IOException("atomic move failed before replacing target")
        }
        val ok = badStore.write("k", "new-content-that-must-not-leak")
        assertFalse(ok)
        assertEquals(listOf("v1"), observedTargetAtMove)
        assertEquals("v1", store.read("k"))
        assertEquals(1, dir.listFiles().orEmpty().size)
    }

    @Test
    fun `concurrent same id writers serialize per id and leave only complete JSON without temp files`() {
        val dir = tempFolder.newFolder("conc")
        val store = FileDraftMeasurementConfigStore(dir)
        val candidates = (0 until 16).map { "{\"writer\":$it,\"pad\":\"${"x".repeat(2000)}\"}" }.toSet()

        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val done = CountDownLatch(64)
        repeat(64) { i ->
            pool.submit {
                try {
                    start.await()
                    store.write("same-id", candidates.elementAt(i % candidates.size))
                } finally {
                    done.countDown()
                }
            }
        }
        start.countDown()
        assertTrue(done.await(15, TimeUnit.SECONDS))
        pool.shutdownNow()

        val finalText = store.read("same-id")
        assertTrue("final target must be one complete written payload", finalText in candidates)
        assertEquals(1, dir.listFiles().orEmpty().size)
    }
}
