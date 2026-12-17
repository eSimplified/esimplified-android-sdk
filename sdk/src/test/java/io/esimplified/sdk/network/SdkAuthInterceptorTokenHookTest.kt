package io.esimplified.sdk.network

import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.auth.RefreshedTokens
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SdkAuthInterceptorTokenHookTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var sessionManager: DefaultSessionManager
    private val hookCalls = AtomicInteger(0)
    private val seenAuthorizations = ConcurrentLinkedQueue<String>()

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        sessionManager = DefaultSessionManager(FakeSecureStorage())
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `a 401 calls the hook instead of auth token and retries once with the new token`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serveAcceptingOnly("Bearer hook-access")
        val client = clientWith(hookReturning("hook-access", "hook-refresh"))

        val code = execute(client)

        assertEquals(200, code)
        assertEquals(1, hookCalls.get())
        assertEquals(listOf("Bearer old-access", "Bearer hook-access"), seenAuthorizations.toList())
        assertFalse(recordedPaths().any { it.contains("auth/token") })
    }

    @Test
    fun `the hook's tokens are saved through the session`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serveAcceptingOnly("Bearer hook-access")

        execute(clientWith(hookReturning("hook-access", "hook-refresh", expiresInSeconds = 7200)))

        val saved = sessionManager.getAuthState() as Auth.Authenticated
        assertEquals("hook-access", saved.accessToken)
        assertEquals("hook-refresh", saved.refreshToken)
        assertEquals("user-123", saved.user.id)
        assertTrue(saved.expires.isAfter(LocalDateTime.now().plusSeconds(7000)))
    }

    @Test
    fun `a token about to expire is renewed by the hook before the request`() {
        sessionManager.save(authenticated(expiresInSeconds = 60))
        serveAcceptingOnly("Bearer hook-access")

        val code = execute(clientWith(hookReturning("hook-access", "hook-refresh")))

        assertEquals(200, code)
        assertEquals(1, hookCalls.get())
        assertEquals(listOf("Bearer hook-access"), seenAuthorizations.toList())
    }

    @Test
    fun `a hook that refuses the session ends it and fails with authenticationRequired`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serveAcceptingOnly("Bearer never")
        val failing = object : TokenRefresher {
            override suspend fun refreshTokens(): RefreshedTokens {
                hookCalls.incrementAndGet()
                throw IllegalStateException("partner refused the session")
            }
        }

        val thrown = runCatching { execute(clientWith(failing)) }.exceptionOrNull()

        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertFalse(sessionManager.isAuthenticated())
        assertEquals(1, hookCalls.get())
    }

    @Test
    fun `a hook that returns an empty access token ends the session`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serveAcceptingOnly("Bearer never")

        val thrown = runCatching { execute(clientWith(hookReturning("", "hook-refresh"))) }.exceptionOrNull()

        assertTrue(thrown is SdkError.AuthenticationRequired)
        assertFalse(sessionManager.isAuthenticated())
    }

    @Test
    fun `requests that need a token at the same time share one hook call`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serveAcceptingOnly("Bearer hook-access")
        val slowHook = object : TokenRefresher {
            override suspend fun refreshTokens(): RefreshedTokens {
                hookCalls.incrementAndGet()
                delay(200)
                return RefreshedTokens("hook-access", "hook-refresh", 3600)
            }
        }
        val client = clientWith(slowHook)

        val codes = executeConcurrently(client, threads = 5)

        assertEquals(List(5) { 200 }, codes)
        assertEquals(1, hookCalls.get())
    }

    private fun hookReturning(access: String, refresh: String, expiresInSeconds: Long = 3600) =
        object : TokenRefresher {
            override suspend fun refreshTokens(): RefreshedTokens {
                hookCalls.incrementAndGet()
                return RefreshedTokens(access, refresh, expiresInSeconds)
            }
        }

    private fun clientWith(refresher: TokenRefresher): OkHttpClient {
        val config = SdkConfig.forTesting(baseUrl = mockWebServer.url("/").toString().trimEnd('/'))
        return OkHttpClient.Builder()
            .addInterceptor(SdkAuthInterceptor(sessionManager, config, refresher))
            .build()
    }

    private fun serveAcceptingOnly(authorization: String) {
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val header = request.getHeader("authorization").orEmpty()
                if (request.path.orEmpty().contains("api/test")) seenAuthorizations.add(header)
                return if (header == authorization) MockResponse().setResponseCode(200)
                else MockResponse().setResponseCode(401)
            }
        }
    }

    private fun recordedPaths(): List<String> =
        (1..mockWebServer.requestCount).map { mockWebServer.takeRequest().path.orEmpty() }

    private fun execute(client: OkHttpClient): Int =
        client.newCall(Request.Builder().url(mockWebServer.url("/api/test")).build()).execute().use { it.code }

    private fun executeConcurrently(client: OkHttpClient, threads: Int): List<Int> {
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val codes = ConcurrentLinkedQueue<Int>()
        repeat(threads) {
            pool.submit {
                start.await()
                runCatching { codes.add(execute(client)) }
            }
        }
        start.countDown()
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.SECONDS)
        return codes.toList()
    }

    private fun authenticated(expiresInSeconds: Long) = Auth.Authenticated(
        user = Customer(id = "user-123", email = "test@example.com"),
        expires = LocalDateTime.now().plusSeconds(expiresInSeconds),
        accessToken = "old-access",
        refreshToken = "old-refresh",
    )
}
