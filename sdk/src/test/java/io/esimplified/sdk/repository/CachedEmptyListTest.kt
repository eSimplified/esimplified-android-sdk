package io.esimplified.sdk.repository

import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.network.SdkError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import kotlin.time.Duration

class CachedEmptyListTest {

    private val cache = SdkCache()

    @Test
    fun `a cached empty list is returned when the refresh fails`() = runBlocking {
        cache.cachedListResult<String>(KEY, forceRefresh = false, ttl = Duration.ZERO) { emptyList() }

        val result = cache.cachedListResult<String>(KEY, forceRefresh = true, ttl = Duration.ZERO) {
            throw UnknownHostException("api")
        }

        assertEquals(emptyList<String>(), result.listOrThrow())
        assertTrue(result.isStale)
        assertTrue(result.failure is SdkError.NoInternetConnection)
    }

    @Test
    fun `a failed refresh with nothing cached still throws`() = runBlocking {
        val result = cache.cachedListResult<String>(KEY, forceRefresh = true, ttl = Duration.ZERO) {
            throw UnknownHostException("api")
        }

        val thrown = runCatching { result.listOrThrow() }.exceptionOrNull()

        assertTrue(thrown is SdkError.NoInternetConnection)
        assertEquals(false, result.isStale)
    }

    @Test
    fun `a fresh empty list is returned as it is`() = runBlocking {
        val result = cache.cachedListResult<String>(KEY, forceRefresh = true, ttl = Duration.ZERO) { emptyList() }

        assertEquals(emptyList<String>(), result.listOrThrow())
        assertEquals(false, result.isStale)
    }

    private companion object {
        const val KEY = "esims_test"
    }
}
