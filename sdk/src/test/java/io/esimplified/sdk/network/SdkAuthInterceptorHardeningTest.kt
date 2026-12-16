package io.esimplified.sdk.network

import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.SdkLogger
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.auth.RefreshedTokens
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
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
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class SdkAuthInterceptorHardeningTest {

    private class CountingSessionManager(private val delegate: SessionManager) : SessionManager by delegate {
        val authenticationFailures = AtomicInteger(0)
        var failOnSave: RuntimeException? = null
        var keepsSessionOnFailure = false

        override fun save(auth: Auth) {
            if (auth is Auth.Authenticated) failOnSave?.let { throw it }
            delegate.save(auth)
        }

        override fun onAuthenticationFailed() {
            authenticationFailures.incrementAndGet()
            if (!keepsSessionOnFailure) delegate.onAuthenticationFailed()
        }
    }

    private lateinit var mockWebServer: MockWebServer
    private lateinit var sessionManager: CountingSessionManager
    private val hookCalls = AtomicInteger(0)
    private val refreshRequests = AtomicInteger(0)

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        sessionManager = CountingSessionManager(DefaultSessionManager(FakeSecureStorage()))
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
        SdkLog.resetForTesting()
    }

    // region Requests waiting on a failed renewal
    @Test
    fun `requests waiting on a hook that fails do not call it again`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val failing = hook {
            delay(300)
            throw IllegalStateException("partner refused the session")
        }

        val outcomes = executeConcurrently(clientWith(failing), threads = 5)

        assertEquals(5, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals(1, hookCalls.get())
        assertEquals(1, sessionManager.authenticationFailures.get())
        assertFalse(sessionManager.isAuthenticated())
    }

    @Test
    fun `requests waiting on a rejected refresh do not send it again`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never", refreshCode = 400, refreshDelayMillis = 300)

        val outcomes = executeConcurrently(clientWith(null), threads = 5)

        assertEquals(5, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals(1, refreshRequests.get())
        assertEquals(1, sessionManager.authenticationFailures.get())
        assertFalse(sessionManager.isAuthenticated())
    }

    @Test
    fun `requests waiting on an expiring token share one failed hook call`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        serve(acceptedAuthorization = "Bearer never")
        val failing = hook {
            delay(300)
            throw IllegalStateException("partner refused the session")
        }

        val outcomes = executeConcurrently(clientWith(failing), threads = 5)

        assertEquals(5, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals(1, hookCalls.get())
        assertEquals(1, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `requests waiting on a hook that times out share that one failure`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val hanging = hook {
            delay(60_000)
            RefreshedTokens("late", "late", 3600)
        }

        val startedAt = System.nanoTime()
        val outcomes = executeConcurrently(clientWith(hanging, hookTimeout = 400.milliseconds), threads = 4)
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000

        assertEquals(4, outcomes.count { it is IOException && it !is SdkError.AuthenticationRequired })
        assertEquals(1, hookCalls.get())
        assertTrue("Waited $elapsedMillis ms", elapsedMillis < 1_500)
        assertTrue(sessionManager.isAuthenticated())
    }

    @Test
    fun `requests waiting on a rejected refresh do not send it again when the app keeps the session`() {
        sessionManager.keepsSessionOnFailure = true
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never", refreshCode = 400, refreshDelayMillis = 300)

        val outcomes = executeConcurrently(clientWith(null), threads = 5)

        assertEquals(5, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals(
            "refresh requests=1 onAuthenticationFailed=1",
            "refresh requests=${refreshRequests.get()} onAuthenticationFailed=${sessionManager.authenticationFailures.get()}",
        )
    }

    @Test
    fun `requests waiting on a hook that fails do not call it again when the app keeps the session`() {
        sessionManager.keepsSessionOnFailure = true
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val failing = hook {
            delay(300)
            throw IllegalStateException("partner refused the session")
        }

        val outcomes = executeConcurrently(clientWith(failing), threads = 5)

        assertEquals(5, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals(
            "hook calls=1 onAuthenticationFailed=1",
            "hook calls=${hookCalls.get()} onAuthenticationFailed=${sessionManager.authenticationFailures.get()}",
        )
    }
    // endregion

    // region A hook that cannot reach its own server
    @Test
    fun `a hook that is offline keeps the session and the next request calls it again`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer hook-access")
        val offline = AtomicInteger(1)
        val client = clientWith(hook {
            if (offline.getAndDecrement() > 0) throw UnknownHostException("partner.example.com")
            RefreshedTokens("hook-access", "hook-refresh", 3600)
        })

        val first = runCatching { execute(client) }.exceptionOrNull()

        assertTrue("Expected the network failure, got $first", first is UnknownHostException)
        assertEquals("user-123|old-access|old-refresh", savedSession())
        assertEquals(0, sessionManager.authenticationFailures.get())

        assertEquals(200, execute(client))
        assertEquals(2, hookCalls.get())
        assertEquals("user-123|hook-access|hook-refresh", savedSession())
    }

    @Test
    fun `requests waiting on a hook that is offline share that one failure and keep the session`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val offline = hook {
            delay(300)
            throw ConnectException("partner backend unreachable")
        }

        val outcomes = executeConcurrently(clientWith(offline), threads = 5)

        assertEquals(5, outcomes.count { it is ConnectException })
        assertEquals(1, hookCalls.get())
        assertEquals(0, sessionManager.authenticationFailures.get())
        assertTrue(sessionManager.isAuthenticated())
    }

    @Test
    fun `a hook whose server fails keeps the session`() {
        listOf<Throwable>(
            SdkError.ApiError(503, "Service Unavailable"),
            SdkError.NoInternetConnection(),
            SocketTimeoutException("read timed out"),
            IOException("connection reset"),
        ).forEach { failure ->
            sessionManager.save(authenticated(expiresInSeconds = 3600))
            serve(acceptedAuthorization = "Bearer never")

            val thrown = runCatching { execute(clientWith(hook { throw failure })) }.exceptionOrNull()

            assertTrue(
                "$failure: expected it back, got $thrown",
                thrown?.javaClass == failure.javaClass && thrown?.message == failure.message,
            )
            assertTrue("$failure signed the customer out", sessionManager.isAuthenticated())
            assertEquals("$failure called onAuthenticationFailed", 0, sessionManager.authenticationFailures.get())
        }
    }

    @Test
    fun `a hook whose server rejects the session ends it`() {
        listOf<Throwable>(
            SdkError.ApiError(400, "invalid_grant"),
            SdkError.ApiError(401, "Unauthorized"),
            SdkError.ApiError(403, "Forbidden"),
            SdkError.AuthenticationRequired(),
            IllegalStateException("partner refused the session"),
        ).forEach { failure ->
            sessionManager.save(authenticated(expiresInSeconds = 3600))
            val before = sessionManager.authenticationFailures.get()
            serve(acceptedAuthorization = "Bearer never")

            val thrown = runCatching { execute(clientWith(hook { throw failure })) }.exceptionOrNull()

            assertTrue("$failure: expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
            assertFalse("$failure kept the customer signed in", sessionManager.isAuthenticated())
            assertEquals("$failure", before + 1, sessionManager.authenticationFailures.get())
        }
    }
    // endregion

    // region A renewal that returns after the session changed
    @Test
    fun `a refresh that returns after another customer signed in is not saved`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        val held = holdRefresh()

        val thrown = executeWhile(clientWith(null), held) {
            sessionManager.save(Auth.Unauthenticated)
            sessionManager.save(otherCustomer())
        }

        assertEquals("user-b|b-access|b-refresh", savedSession())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a refresh that returns after the same customer signed in again is not saved`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        val held = holdRefresh()

        val thrown = executeWhile(clientWith(null), held) {
            sessionManager.save(
                authenticated(expiresInSeconds = 3600).copy(accessToken = "new-access", refreshToken = "new-refresh")
            )
        }

        assertEquals("user-123|new-access|new-refresh", savedSession())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a refresh that returns after sign-out is not saved`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        val held = holdRefresh()

        val thrown = executeWhile(clientWith(null), held) { sessionManager.save(Auth.Unauthenticated) }

        assertFalse(sessionManager.isAuthenticated())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `hook tokens that arrive after another customer signed in are not saved`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val held = HeldRenewal()
        val late = hook {
            held.started.countDown()
            held.release.await(10, TimeUnit.SECONDS)
            RefreshedTokens("a-refreshed", "a-refresh-2", 3600)
        }

        val thrown = executeWhile(clientWith(late), held) {
            sessionManager.save(Auth.Unauthenticated)
            sessionManager.save(otherCustomer())
        }

        assertEquals("user-b|b-access|b-refresh", savedSession())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `hook tokens that arrive after sign-out are not saved`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val held = HeldRenewal()
        val late = hook {
            held.started.countDown()
            held.release.await(10, TimeUnit.SECONDS)
            RefreshedTokens("a-refreshed", "a-refresh-2", 3600)
        }

        val thrown = executeWhile(clientWith(late), held) { sessionManager.save(Auth.Unauthenticated) }

        assertFalse(sessionManager.isAuthenticated())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a request the server rejected is not sent again as the customer who signed in meanwhile`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        val sentAs = ConcurrentLinkedQueue<String>()
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().contains("auth/token")) {
                    refreshRequests.incrementAndGet()
                    return MockResponse().setResponseCode(500)
                }
                val authorization = request.getHeader("authorization").orEmpty()
                sentAs.add(authorization)
                if (authorization == "Bearer old-access") {
                    sessionManager.save(Auth.Unauthenticated)
                    sessionManager.save(otherCustomer())
                    return MockResponse().setResponseCode(401)
                }
                return MockResponse().setResponseCode(200)
            }
        }

        val thrown = runCatching { execute(clientWith(null)) }.exceptionOrNull()

        assertEquals(listOf("Bearer old-access"), sentAs.toList())
        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals("user-b|b-access|b-refresh", savedSession())
        assertEquals(0, refreshRequests.get())
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a request the server rejected is sent again once another request renewed the same customer's token`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        val sentAs = ConcurrentLinkedQueue<String>()
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val authorization = request.getHeader("authorization").orEmpty()
                sentAs.add(authorization)
                if (authorization == "Bearer old-access") {
                    sessionManager.save(
                        authenticated(expiresInSeconds = 3600).copy(accessToken = "new-access", refreshToken = "new-refresh")
                    )
                    return MockResponse().setResponseCode(401)
                }
                return MockResponse().setResponseCode(200)
            }
        }

        val code = execute(clientWith(null))

        assertEquals(200, code)
        assertEquals(listOf("Bearer old-access", "Bearer new-access"), sentAs.toList())
    }

    @Test
    fun `a request waiting on a renewal is not sent as the customer who signed in meanwhile`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        val held = HeldRenewal()
        val sentAs = ConcurrentLinkedQueue<String>()
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!request.path.orEmpty().contains("auth/token")) {
                    sentAs.add(request.getHeader("authorization").orEmpty())
                    return MockResponse().setResponseCode(200)
                }
                refreshRequests.incrementAndGet()
                held.started.countDown()
                held.release.await(10, TimeUnit.SECONDS)
                return MockResponse().setBody(
                    """{"access_token":"a-refreshed","refresh_token":"a-refresh-2","expires_in":3600}"""
                )
            }
        }
        val client = clientWith(null)
        val pool = Executors.newFixedThreadPool(2)

        val renewing = pool.submit<Throwable?> { runCatching { execute(client) }.exceptionOrNull() }
        assertTrue("The renewal never started", held.started.await(10, TimeUnit.SECONDS))
        val waiting = pool.submit<Throwable?> { runCatching { execute(client) }.exceptionOrNull() }
        Thread.sleep(300)
        sessionManager.save(Auth.Unauthenticated)
        sessionManager.save(otherCustomer())
        held.release.countDown()
        val outcomes = listOf(renewing.get(20, TimeUnit.SECONDS), waiting.get(20, TimeUnit.SECONDS))
        pool.shutdown()

        assertEquals(emptyList<String>(), sentAs.toList())
        assertEquals(2, outcomes.count { it is SdkError.AuthenticationRequired })
        assertEquals("user-b|b-access|b-refresh", savedSession())
        assertEquals(0, sessionManager.authenticationFailures.get())
    }
    // endregion

    // region Hook timeout
    @Test
    fun `a hook that never returns fails the request after the timeout and keeps the session`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val hanging = hook {
            delay(60_000)
            RefreshedTokens("late", "late", 3600)
        }

        val startedAt = System.nanoTime()
        val thrown = runCatching { execute(clientWith(hanging, hookTimeout = 300.milliseconds)) }.exceptionOrNull()
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000

        assertTrue("Expected an IOException, got $thrown", thrown is IOException)
        assertFalse(thrown is SdkError.AuthenticationRequired)
        assertTrue("Waited $elapsedMillis ms", elapsedMillis < 5_000)
        assertTrue(sessionManager.isAuthenticated())
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a hook that gives up through its own timeout keeps the session`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val givingUp = hook {
            withTimeout(50) {
                delay(60_000)
                RefreshedTokens("late", "late", 3600)
            }
        }

        val thrown = runCatching { execute(clientWith(givingUp)) }.exceptionOrNull()

        assertTrue("Expected an IOException, got $thrown", thrown is IOException)
        assertFalse(thrown is SdkError.AuthenticationRequired)
        assertTrue(sessionManager.isAuthenticated())
        assertEquals(0, sessionManager.authenticationFailures.get())
    }

    @Test
    fun `a hook that blocks its thread still times out`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val release = CountDownLatch(1)
        val blocking = hook {
            release.await(20, TimeUnit.SECONDS)
            RefreshedTokens("late", "late", 3600)
        }

        val startedAt = System.nanoTime()
        val thrown = runCatching { execute(clientWith(blocking, hookTimeout = 300.milliseconds)) }.exceptionOrNull()
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        release.countDown()

        assertTrue("Expected an IOException, got $thrown", thrown is IOException)
        assertTrue("Waited $elapsedMillis ms", elapsedMillis < 5_000)
        assertTrue(sessionManager.isAuthenticated())
    }
    // endregion

    // region Nothing but an IOException leaves the interceptor
    @Test
    fun `an expiry too large to add is clamped`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer hook-access")

        val code = execute(clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", Long.MAX_VALUE) }))

        assertEquals(200, code)
        val saved = sessionManager.getAuthState() as Auth.Authenticated
        assertEquals("hook-access", saved.accessToken)
        assertTrue(saved.expires.isAfter(LocalDateTime.now().plusDays(1)))
    }

    @Test
    fun `a negative expiry is clamped to a token that is already due`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer hook-access")

        val before = LocalDateTime.now()
        val code = execute(clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", Long.MIN_VALUE) }))
        val after = LocalDateTime.now()

        assertEquals(200, code)
        val saved = sessionManager.getAuthState() as Auth.Authenticated
        assertFalse("Expiry ${saved.expires} is before $before", saved.expires.isBefore(before))
        assertFalse("Expiry ${saved.expires} is after $after", saved.expires.isAfter(after))
    }

    @Test
    fun `a hook that throws an Error ends the session with authenticationRequired`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")

        val thrown = runCatching { execute(clientWith(hook { throw NotImplementedError("hook not written") })) }
            .exceptionOrNull()

        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertFalse(sessionManager.isAuthenticated())
    }

    @Test
    fun `a session manager that cannot save the hook's tokens fails the request with an IOException`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer hook-access")
        sessionManager.failOnSave = IllegalStateException("disk full")

        val thrown = runCatching { execute(clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", 3600) })) }
            .exceptionOrNull()

        assertSaveFailureKeptTheSession(thrown)
    }

    @Test
    fun `a session manager that cannot save refreshed tokens fails the request with an IOException`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer refreshed-access")
        sessionManager.failOnSave = IllegalStateException("disk full")

        val thrown = runCatching { execute(clientWith(null)) }.exceptionOrNull()

        assertSaveFailureKeptTheSession(thrown)
    }

    private fun assertSaveFailureKeptTheSession(thrown: Throwable?) {
        assertTrue("Expected an IOException, got $thrown", thrown is IOException)
        assertFalse("Expected the save failure, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertEquals("disk full", thrown?.cause?.message)
        assertEquals(0, sessionManager.authenticationFailures.get())
        assertEquals("user-123|old-access|old-refresh", savedSession())
    }
    // endregion

    // region A hook that is still running after its timeout
    @Test
    fun `a hook that ignores its timeout is not called again while it is still running`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer never")
        val release = CountDownLatch(1)
        val stuck = hook {
            release.await(20, TimeUnit.SECONDS)
            RefreshedTokens("late", "late", 3600)
        }
        val client = clientWith(stuck, hookTimeout = 200.milliseconds)

        val first = runCatching { execute(client) }.exceptionOrNull()
        val second = runCatching { execute(client) }.exceptionOrNull()
        release.countDown()

        assertTrue("Expected a timeout, got $first", first is IOException && first !is SdkError.AuthenticationRequired)
        assertTrue("Expected a timeout, got $second", second is IOException && second !is SdkError.AuthenticationRequired)
        assertEquals(1, hookCalls.get())
        assertTrue(sessionManager.isAuthenticated())
    }

    @Test
    fun `a hook that finished after its timeout is called again on the next request`() {
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        serve(acceptedAuthorization = "Bearer hook-access")
        val slowOnce = CountDownLatch(1)
        val recovering = hook {
            if (hookCalls.get() == 1) slowOnce.await(20, TimeUnit.SECONDS)
            RefreshedTokens("hook-access", "hook-refresh", 3600)
        }
        val client = clientWith(recovering, hookTimeout = 200.milliseconds)

        val first = runCatching { execute(client) }.exceptionOrNull()
        slowOnce.countDown()
        val second = execute(client)

        assertTrue("Expected a timeout, got $first", first is IOException && first !is SdkError.AuthenticationRequired)
        assertEquals(200, second)
        assertEquals(2, hookCalls.get())
    }
    // endregion

    // region A token response that cannot be read
    @Test
    fun `a token response with a missing field is not repeated in the failure or the log`() {
        assertTokenResponseIsNotRepeated(
            """{"access_token":"SECRET-NEW-ACCESS","refresh_token":"SECRET-NEW-REFRESH","expires_in":3600,"user":{"email":"private@example.com"}}"""
        )
    }

    @Test
    fun `a token response that is cut off is not repeated in the failure or the log`() {
        assertTokenResponseIsNotRepeated(
            """{"access_token":"SECRET-NEW-ACCESS","refresh_token":"SECRET-NEW-REFRESH","user":{"email":"private@example.com""""
        )
    }

    private fun assertTokenResponseIsNotRepeated(tokenResponse: String) {
        val logged = ConcurrentLinkedQueue<String>()
        SdkLog.delegate = SdkLogger { _, message, throwable -> logged.add(message + " " + throwable.withCauses()) }
        sessionManager.save(authenticated(expiresInSeconds = 3600))
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().contains("auth/token")) MockResponse().setBody(tokenResponse)
                else MockResponse().setResponseCode(401)
        }

        val thrown = runCatching { execute(clientWith(null)) }.exceptionOrNull()

        assertTrue("Expected an IOException, got $thrown", thrown is IOException)
        val seen = thrown.withCauses() + logged.joinToString(" ")
        assertEquals(
            "access token=false refresh token=false email=false",
            "access token=${"SECRET-NEW-ACCESS" in seen} refresh token=${"SECRET-NEW-REFRESH" in seen}" +
                " email=${"private@example.com" in seen}",
        )
        assertTrue(sessionManager.isAuthenticated())
    }

    private fun Throwable?.withCauses(): String =
        generateSequence(this) { it.cause }.take(8).joinToString(" ") { it.toString() }
    // endregion

    // region Short-lived tokens
    @Test
    fun `a two minute token from the hook is not renewed before every request`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        serve(acceptedAuthorization = "Bearer hook-access")
        val client = clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", 120) })

        val codes = List(4) { execute(client) }

        assertEquals(List(4) { 200 }, codes)
        assertEquals(1, hookCalls.get())
    }

    @Test
    fun `a two minute token from auth token is not renewed before every request`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        serve(acceptedAuthorization = "Bearer refreshed-access", refreshExpiresIn = 120)
        val client = clientWith(null)

        val codes = List(4) { execute(client) }

        assertEquals(List(4) { 200 }, codes)
        assertEquals(1, refreshRequests.get())
    }

    @Test
    fun `a short-lived token is renewed once it is inside the last fifth of its life`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        serve(acceptedAuthorization = "Bearer hook-access")
        val client = clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", 120) })
        execute(client)
        val issued = sessionManager.getAuthState() as Auth.Authenticated

        sessionManager.save(issued.copy(expires = LocalDateTime.now().plusSeconds(20)))
        execute(client)

        assertEquals(2, hookCalls.get())
    }

    @Test
    fun `a long-lived token is still renewed five minutes before it expires`() {
        sessionManager.save(authenticated(expiresInSeconds = 30))
        serve(acceptedAuthorization = "Bearer hook-access")
        val client = clientWith(hook { RefreshedTokens("hook-access", "hook-refresh", 7200) })
        execute(client)
        val issued = sessionManager.getAuthState() as Auth.Authenticated

        sessionManager.save(issued.copy(expires = LocalDateTime.now().plusSeconds(240)))
        execute(client)

        assertEquals(2, hookCalls.get())
    }
    // endregion

    private fun hook(refresh: suspend () -> RefreshedTokens) = object : TokenRefresher {
        override suspend fun refreshTokens(): RefreshedTokens {
            hookCalls.incrementAndGet()
            return refresh()
        }
    }

    @Test
    fun `the hook gets as long as a normal request`() {
        assertEquals(60.seconds, SdkAuthInterceptor.HOOK_TIMEOUT)
    }

    private fun clientWith(refresher: TokenRefresher?, hookTimeout: Duration = SdkAuthInterceptor.HOOK_TIMEOUT): OkHttpClient {
        val config = SdkConfig.forTesting(baseUrl = mockWebServer.url("/").toString().trimEnd('/'))
        return OkHttpClient.Builder()
            .addInterceptor(SdkAuthInterceptor(sessionManager, config, refresher, hookTimeout))
            .build()
    }

    private fun serve(
        acceptedAuthorization: String,
        refreshCode: Int = 200,
        refreshDelayMillis: Long = 0,
        refreshExpiresIn: Int = 3600,
    ) {
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().contains("auth/token")) {
                    refreshRequests.incrementAndGet()
                    return MockResponse()
                        .setResponseCode(refreshCode)
                        .setBodyDelay(refreshDelayMillis, TimeUnit.MILLISECONDS)
                        .setBody(
                            """{"access_token":"refreshed-access","refresh_token":"refreshed-refresh","expires_in":$refreshExpiresIn}"""
                        )
                }
                val authorized = request.getHeader("authorization") == acceptedAuthorization
                return MockResponse().setResponseCode(if (authorized) 200 else 401)
            }
        }
    }

    private fun execute(client: OkHttpClient): Int =
        client.newCall(Request.Builder().url(mockWebServer.url("/api/test")).build()).execute().use { it.code }

    private fun executeConcurrently(client: OkHttpClient, threads: Int): List<Throwable?> {
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val outcomes = ConcurrentLinkedQueue<Result<Int>>()
        repeat(threads) {
            pool.submit {
                start.await()
                outcomes.add(runCatching { execute(client) })
            }
        }
        start.countDown()
        pool.shutdown()
        pool.awaitTermination(20, TimeUnit.SECONDS)
        return outcomes.map { it.exceptionOrNull() }
    }

    private class HeldRenewal {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
    }

    private fun holdRefresh(): HeldRenewal {
        val held = HeldRenewal()
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!request.path.orEmpty().contains("auth/token")) return MockResponse().setResponseCode(401)
                refreshRequests.incrementAndGet()
                held.started.countDown()
                held.release.await(10, TimeUnit.SECONDS)
                return MockResponse().setBody(
                    """{"access_token":"a-refreshed","refresh_token":"a-refresh-2","expires_in":3600}"""
                )
            }
        }
        return held
    }

    private fun executeWhile(client: OkHttpClient, held: HeldRenewal, change: () -> Unit): Throwable? {
        val pool = Executors.newSingleThreadExecutor()
        val outcome = pool.submit<Throwable?> { runCatching { execute(client) }.exceptionOrNull() }
        assertTrue("The renewal never started", held.started.await(10, TimeUnit.SECONDS))
        change()
        held.release.countDown()
        val thrown = outcome.get(20, TimeUnit.SECONDS)
        pool.shutdown()
        return thrown
    }

    private fun savedSession(): String {
        val saved = sessionManager.getAuthState() as? Auth.Authenticated ?: return "signed out"
        return "${saved.user.id}|${saved.accessToken}|${saved.refreshToken}"
    }

    private fun otherCustomer() = Auth.Authenticated(
        user = Customer(id = "user-b", email = "b@example.com"),
        expires = LocalDateTime.now().plusSeconds(3600),
        accessToken = "b-access",
        refreshToken = "b-refresh",
    )

    private fun authenticated(expiresInSeconds: Long) = Auth.Authenticated(
        user = Customer(id = "user-123", email = "test@example.com"),
        expires = LocalDateTime.now().plusSeconds(expiresInSeconds),
        accessToken = "old-access",
        refreshToken = "old-refresh",
    )
}
