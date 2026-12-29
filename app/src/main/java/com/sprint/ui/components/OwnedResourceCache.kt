package com.sprint.ui.components

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.ensureActive

class OwnedResourceLease<V> internal constructor(
    val value: V,
    private val onRelease: () -> Unit,
) {
    private val released = AtomicBoolean(false)

    fun release() {
        if (released.compareAndSet(false, true)) onRelease()
    }
}

class OwnedResourceCache<K, V>(
    private val maxEntries: Int,
    private val releaseResource: (V) -> Unit,
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be >= 1" }
    }

    private class Entry<V>(val value: V, var refs: Int)

    private val lock = Any()
    private val entries = LinkedHashMap<K, Entry<V>>(16, 0.75f, true)
    private var closed = false

    fun put(key: K, value: V) {
        val releases = mutableListOf<V>()
        synchronized(lock) {
            if (closed) {
                releases += value
            } else {
                val existing = entries.remove(key)
                if (existing != null) {
                    if (existing.value === value) {
                        entries[key] = existing
                        return
                    }
                    existing.refs -= 1
                    if (existing.refs == 0) releases += existing.value
                }
                entries[key] = Entry(value, 1)
                val iterator = entries.entries.iterator()
                while (entries.size > maxEntries && iterator.hasNext()) {
                    val evicted = iterator.next().value
                    iterator.remove()
                    evicted.refs -= 1
                    if (evicted.refs == 0) releases += evicted.value
                }
            }
        }
        releases.forEach { releaseSafely(it) }
    }

    fun acquire(key: K): OwnedResourceLease<V>? {
        val entry: Entry<V>? = synchronized(lock) {
            if (closed) {
                null
            } else {
                val found = entries[key]
                if (found != null) {
                    found.refs += 1
                }
                found
            }
        }
        return entry?.let { leased ->
            OwnedResourceLease(value = leased.value, onRelease = { releaseEntry(leased) })
        }
    }

    fun clear() {
        val releases = mutableListOf<V>()
        synchronized(lock) {
            val iterator = entries.values.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                entry.refs -= 1
                if (entry.refs == 0) releases += entry.value
                iterator.remove()
            }
        }
        releases.forEach { releaseSafely(it) }
    }

    fun close() {
        synchronized(lock) {
            closed = true
        }
        clear()
    }

    fun activeEntryCount(): Int = synchronized(lock) { entries.size }

    fun isClosed(): Boolean = synchronized(lock) { closed }

    private fun releaseEntry(entry: Entry<V>) {
        val release: V? = synchronized(lock) {
            if (entry.refs <= 0) {
                null
            } else {
                entry.refs -= 1
                if (entry.refs == 0) entry.value else null
            }
        }
        if (release != null) releaseSafely(release)
    }

    private fun releaseSafely(value: V) {
        runCatching { releaseResource(value) }
    }
}


suspend fun <R> deliverResourceWithCleanup(
    ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
    beforeReturnHook: () -> Unit = {},
    releaseOnFailure: (R) -> Unit,
    producer: suspend (onAcquired: (R) -> Unit) -> R?,
): R? {
    var acquired: R? = null
    try {
        val result = kotlinx.coroutines.withContext(ioDispatcher) {
            producer { value -> acquired = value }
        }
        beforeReturnHook()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return result
    } catch (failure: Throwable) {
        val pending = acquired
        if (pending != null) {
            runCatching { releaseOnFailure(pending) }
        }
        throw failure
    }
}


suspend fun <V, R> deliverCachedLeaseHit(
    acquireLease: () -> OwnedResourceLease<V>?,
    wrap: (value: V, releaseCacheLease: () -> Unit) -> R,
    onAcquired: (R) -> Unit,
): R? {
    val cacheLease = acquireLease() ?: return null
    val wrapped = wrap(cacheLease.value) { cacheLease.release() }
    onAcquired(wrapped)
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    return wrapped
}
