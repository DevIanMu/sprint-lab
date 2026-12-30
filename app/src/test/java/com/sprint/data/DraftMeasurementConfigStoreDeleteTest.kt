package com.sprint.data

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftMeasurementConfigStoreDeleteTest {
    @Test
    fun `delete removes owned sidecar and rejects unsafe ids`() {
        val dir = Files.createTempDirectory("sprint-sidecar-delete").toFile()
        try {
            val store = FileDraftMeasurementConfigStore(dir)
            assertTrue(store.write("draft-1", "{\"gatesVerified\":false}"))
            assertEquals("{\"gatesVerified\":false}", store.read("draft-1"))

            assertFalse(store.delete("../outside"))
            assertTrue(store.delete("draft-1"))
            assertNull(store.read("draft-1"))
            assertTrue(store.delete("draft-1"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
