package com.sprint.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VideoStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `finalizeVideo renames non empty temp to id mp4 and removes temp`() {
        val owned = tempFolder.newFolder("owned")
        val store = VideoStore(owned)
        val temp = tempFolder.newFile("recording.tmp").apply { writeText("video-bytes") }

        val target = store.finalizeVideo("attempt-1", temp)

        assertEquals("attempt-1.mp4", target.name)
        assertTrue(target.parentFile!!.canonicalFile == owned.canonicalFile)
        assertEquals("video-bytes", target.readText())
        assertFalse(temp.exists())
    }

    @Test
    fun `finalizeVideo rejects missing or empty temp`() {
        val owned = tempFolder.newFolder("owned")
        val store = VideoStore(owned)
        val empty = tempFolder.newFile("empty.tmp")

        assertThrowsIllegalArgument { store.finalizeVideo("missing", File(empty.parentFile, "absent.tmp")) }
        assertThrowsIllegalArgument { store.finalizeVideo("empty", empty) }
        assertEquals(0, owned.listFiles()!!.size)
    }

    @Test
    fun `finalizeVideo never overwrites existing target`() {
        val owned = tempFolder.newFolder("owned")
        val store = VideoStore(owned)
        val existing = File(owned, "dup.mp4").apply { writeText("original") }
        val temp = tempFolder.newFile("new.tmp").apply { writeText("replacement") }

        assertThrowsIllegalArgument { store.finalizeVideo("dup", temp) }

        assertEquals("original", existing.readText())
        assertEquals("replacement", temp.readText())
    }

    @Test
    fun `finalizeVideo copies and deletes temp when rename fails`() {
        val owned = tempFolder.newFolder("owned")
        val store = VideoStore(owned) { _, _ -> false }
        val temp = tempFolder.newFile("fallback.tmp").apply { writeText("fallback-bytes") }

        val target = store.finalizeVideo("fallback-id", temp)

        assertEquals("fallback-bytes", target.readText())
        assertFalse(temp.exists())
    }

    @Test
    fun `finalizeVideo rejects path traversal ids`() {
        val owned = tempFolder.newFolder("owned")
        val store = VideoStore(owned)
        val temp = tempFolder.newFile("safe.tmp").apply { writeText("data") }

        listOf("../escape", "..\\escape", "a/b", "a\\b", "", "..", ".").forEach { badId ->
            assertThrowsIllegalArgument { store.finalizeVideo(badId, temp) }
        }

        assertFalse(File(owned.parentFile, "escape.mp4").exists())
        assertTrue(temp.exists())
    }

    @Test
    fun `deleteOwned deletes only direct id mp4 inside own directory`() {
        val owned = tempFolder.newFolder("owned")
        val outside = File(owned.parentFile, "outside.mp4").apply { writeText("keep") }
        val ownedVideo = File(owned, "owned-1.mp4").apply { writeText("mine") }
        val nestedDir = File(owned, "sub").apply { mkdirs() }
        val nestedVideo = File(nestedDir, "nested.mp4").apply { writeText("nested") }
        val store = VideoStore(owned)

        assertFalse(store.deleteOwned("../outside"))
        assertFalse(store.deleteOwned("sub/nested"))
        assertFalse(store.deleteOwned("..\\outside"))
        assertTrue(outside.exists())
        assertTrue(nestedVideo.exists())

        assertTrue(store.deleteOwned("owned-1"))
        assertFalse(ownedVideo.exists())
        assertFalse(store.deleteOwned("owned-1"))
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        }
    }
}
