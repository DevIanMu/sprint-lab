package com.sprint.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OwnedResourceCacheTest {
    private class FakeBitmap(val label: String) {
        var recycleCount = 0
        fun recycle() { recycleCount++ }
    }

    private fun newCache(maxEntries: Int = 2) = OwnedResourceCache<String, FakeBitmap>(maxEntries) { it.recycle() }

    @Test
    fun `evicted bitmap is not recycled while UI lease held and freed once after lease release`() {
        val cache = newCache(maxEntries = 2)
        val b1 = FakeBitmap("1")
        val b2 = FakeBitmap("2")
        val b3 = FakeBitmap("3")
        val b4 = FakeBitmap("4")
        cache.put("a", b1)
        val uiLease = cache.acquire("a")
        assertNotNull(uiLease)
        assertSame(b1, uiLease!!.value)

        cache.put("b", b2)
        cache.put("c", b3)
        cache.put("d", b4)
        assertEquals(0, b1.recycleCount)
        assertEquals(1, b2.recycleCount)
        assertEquals(0, b3.recycleCount)

        uiLease.release()
        uiLease.release()
        assertEquals(1, b1.recycleCount)
        assertEquals(2, cache.activeEntryCount())
    }

    @Test
    fun `replacement keeps old bitmap alive for existing lease and releases replaced unleased bitmap immediately`() {
        val cache = newCache(4)
        val oldBmp = FakeBitmap("old")
        val newBmp = FakeBitmap("new")
        cache.put("k", oldBmp)
        val oldLease = cache.acquire("k")!!

        cache.put("k", newBmp)
        assertEquals(0, oldBmp.recycleCount)
        val activeLease = cache.acquire("k")!!
        assertSame(newBmp, activeLease.value)
        activeLease.release()

        oldLease.release()
        assertEquals(1, oldBmp.recycleCount)

        val thirdBmp = FakeBitmap("third")
        cache.put("k", thirdBmp)
        assertEquals(1, newBmp.recycleCount)
    }

    @Test
    fun `close with in-flight late result never caches after close and defers recycle to outstanding lease`() {
        val cache = newCache(4)
        val shown = FakeBitmap("shown")
        cache.put("shown", shown)
        val lease = cache.acquire("shown")!!

        cache.close()
        assertEquals(0, shown.recycleCount)
        assertNull(cache.acquire("shown"))

        val lateDecoded = FakeBitmap("late-in-flight")
        cache.put("late", lateDecoded)
        assertEquals(1, lateDecoded.recycleCount)
        assertNull(cache.acquire("late"))
        assertEquals(0, cache.activeEntryCount())

        lease.release()
        assertEquals(1, shown.recycleCount)
    }
}
