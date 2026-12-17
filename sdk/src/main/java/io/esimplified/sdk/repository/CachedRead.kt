package io.esimplified.sdk.repository

import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.network.cacheKeyFamily
import kotlinx.coroutines.CancellationException
import io.esimplified.sdk.SdkLog
import kotlin.time.Duration

// region Cached reads
internal suspend inline fun <reified T : Any> SdkCache.cachedResult(
    key: String,
    forceRefresh: Boolean,
    ttl: Duration,
    fetch: () -> T,
): RepositoryResult<T?> {
    if (!forceRefresh) {
        val fresh = get<T>(key)
        if (fresh != null) return RepositoryResult(fresh)
    }
    val startedAt = invalidationCount(key)
    return try {
        val fetched = fetch()
        setUnlessInvalidatedSince(startedAt, key, fetched, ttl)
        RepositoryResult(fetched)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        val expired = getExpired<T>(key)
        SdkLog.w("Cached read failed for ${key.cacheKeyFamily()}, serving cached=${expired != null}", error)
        RepositoryResult(expired, isStale = expired != null, failure = error.asSdkError())
    }
}

internal suspend inline fun <reified T : Any> SdkCache.cachedListResult(
    key: String,
    forceRefresh: Boolean,
    ttl: Duration,
    fetch: () -> List<T>,
): RepositoryResult<List<T>> {
    val result = cachedResult<List<T>>(key, forceRefresh, ttl, fetch)
    return RepositoryResult(
        value = result.value ?: emptyList(),
        isStale = result.isStale,
        failure = result.failure,
    )
}
// endregion

// region Unwrapping
internal fun <T : Any> RepositoryResult<T?>.valueOrThrow(): T {
    val cached = value
    if (cached != null) return cached
    throw failure.orUnknown()
}

internal fun <T> RepositoryResult<List<T>>.listOrThrow(): List<T> {
    val failed = failure
    if (value.isNotEmpty() || isStale || failed == null) return value
    throw failed.orUnknown()
}

internal inline fun <T> listResultOf(read: () -> List<T>): RepositoryResult<List<T>> =
    resultOf(emptyList(), read)

internal inline fun <T : Any> nullableResultOf(read: () -> T?): RepositoryResult<T?> =
    resultOf(null, read)

internal inline fun <T> resultOf(empty: T, read: () -> T): RepositoryResult<T> =
    try {
        RepositoryResult(read())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Throwable) {
        RepositoryResult(empty, failure = failure.asSdkError())
    }

// endregion

// region Combining
internal fun <T> combineResults(
    first: RepositoryResult<List<T>>,
    second: RepositoryResult<List<T>>,
): RepositoryResult<List<T>> = RepositoryResult(
    value = first.value + second.value,
    isStale = first.isStale || second.isStale,
    failure = first.failure ?: second.failure,
)
// endregion
