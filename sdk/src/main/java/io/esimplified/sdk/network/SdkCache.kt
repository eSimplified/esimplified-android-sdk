package io.esimplified.sdk.network

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal fun String.cacheKeyFamily(): String = substringBefore('_') + "_"

internal class SdkCache(
    private val defaultTtl: Duration = DEFAULT_TTL,
    private val isEnabled: Boolean = true,
    private val owner: (() -> String?)? = null,
) {

    internal class Entry(val data: Any, val expiresAt: Long) {
        val isExpired: Boolean get() = System.currentTimeMillis() >= expiresAt
    }

    internal val store = ConcurrentHashMap<String, Entry>()
    private val lock = Any()
    private var clears = 0L
    private var currentOwner: String? = null
    private var ownerKnown = false
    private val familyInvalidations = mutableMapOf<String, Long>()

    // region Reads
    inline fun <reified T : Any> get(key: String): T? {
        dropEntriesOfAnotherOwner()
        val entry = store[key] ?: return null
        if (entry.isExpired) return null
        return entry.data as? T
    }

    inline fun <reified T : Any> getExpired(key: String): T? {
        dropEntriesOfAnotherOwner()
        return store[key]?.data as? T
    }
    // endregion

    // region Writes
    fun set(key: String, value: Any, ttl: Duration? = null) {
        dropEntriesOfAnotherOwner()
        val resolvedTtl = if (isEnabled) ttl ?: defaultTtl else Duration.ZERO
        store[key] = Entry(value, System.currentTimeMillis() + resolvedTtl.inWholeMilliseconds)
    }

    fun setUnlessInvalidatedSince(startedAt: Long, key: String, value: Any, ttl: Duration? = null) {
        dropEntriesOfAnotherOwner()
        synchronized(lock) {
            if (invalidationCount(key) == startedAt) set(key, value, ttl)
        }
    }

    fun remove(key: String) {
        synchronized(lock) {
            markInvalidated(key)
            store.remove(key)
        }
    }

    fun removeWithPrefix(prefix: String) {
        synchronized(lock) {
            markInvalidated(prefix)
            val keysToRemove = store.keys.filter { it.startsWith(prefix) }
            keysToRemove.forEach { store.remove(it) }
        }
    }

    fun clear() {
        synchronized(lock) {
            clears++
            store.clear()
        }
    }
    // endregion

    // region Owner
    fun dropEntriesOfAnotherOwner() {
        val ownerNow = (owner ?: return).invoke()
        synchronized(lock) {
            if (ownerKnown && ownerNow != currentOwner) {
                clears++
                store.clear()
            }
            currentOwner = ownerNow
            ownerKnown = true
        }
    }
    // endregion

    // region Invalidations
    fun invalidationCount(key: String): Long {
        dropEntriesOfAnotherOwner()
        return synchronized(lock) {
            clears + (familyInvalidations[key.cacheKeyFamily()] ?: 0L)
        }
    }

    private fun markInvalidated(keyOrPrefix: String) {
        val family = keyOrPrefix.cacheKeyFamily()
        familyInvalidations[family] = (familyInvalidations[family] ?: 0L) + 1
    }
    // endregion

    internal companion object {
        val DEFAULT_TTL: Duration = 3600.seconds
    }
}
