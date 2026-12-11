package io.esimplified.sdk.repository

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.network.SdkError
import io.esimplified.sdk.repository.impl.AuthRepositoryImpl
import io.esimplified.sdk.repository.impl.UserRepositoryImpl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create
import java.time.LocalDateTime

class SessionHandlingRepositoryTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var apiService: ApiService
    private val storage = FakeSecureStorage()
    private val sessionManager = DefaultSessionManager(storage)

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        apiService = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()
        sessionManager.save(
            Auth.Authenticated(
                user = Customer(id = "user-123", email = "session@example.com"),
                accessToken = "access",
                refreshToken = "refresh",
                expires = LocalDateTime.now().plusHours(1),
            )
        )
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
    }

    // region loginWithRefreshToken
    @Test
    fun `a 500 keeps the session and throws the ApiError`() = assertKeepsSession(500)

    @Test
    fun `a 503 keeps the session and throws the ApiError`() = assertKeepsSession(503)

    @Test
    fun `a 429 keeps the session and throws the ApiError`() = assertKeepsSession(429)

    @Test
    fun `a 400 ends the session`() = assertEndsSession(400)

    @Test
    fun `a 401 ends the session`() = assertEndsSession(401)

    @Test
    fun `a 403 ends the session`() = assertEndsSession(403)

    @Test
    fun `the ApiError carries the server's message and code`() = runBlocking {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(503).setBody("""{"detail":"upstream down","code":"provider_error"}""")
        )

        val thrown = runCatching { authRepository().loginWithRefreshToken("refresh") }.exceptionOrNull() as SdkError.ApiError

        assertEquals("upstream down", thrown.message)
        assertEquals("provider_error", thrown.apiCode)
    }
    // endregion

    // region updateProfile reads the email from the session
    @Test
    fun `updateProfile does not send the session's own email as a new one`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true}"""))
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        UserRepositoryImpl(apiService, sessionManager)
            .updateProfile(firstName = "Ann", email = "session@example.com")

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertFalse("Sent $body", body.contains("new_email"))
    }

    @Test
    fun `updateProfile sends a changed email as the new one`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true}"""))
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        UserRepositoryImpl(apiService, sessionManager)
            .updateProfile(email = "new@example.com")

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertTrue("Sent $body", body.contains("new@example.com"))
    }
    // endregion

    private fun authRepository() = AuthRepositoryImpl(apiService, sessionManager, storage, SdkCache())

    private fun assertKeepsSession(statusCode: Int) = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(statusCode).setBody("""{"detail":"try later"}"""))

        val thrown = runCatching { authRepository().loginWithRefreshToken("refresh") }.exceptionOrNull()

        assertTrue("Expected an ApiError, got $thrown", thrown is SdkError.ApiError)
        assertEquals(statusCode, (thrown as SdkError.ApiError).statusCode)
        assertTrue(sessionManager.isAuthenticated())
    }

    private fun assertEndsSession(statusCode: Int) = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(statusCode).setBody("""{"error":"invalid_grant"}"""))

        val thrown = runCatching { authRepository().loginWithRefreshToken("refresh") }.exceptionOrNull()

        assertTrue("Expected AuthenticationRequired, got $thrown", thrown is SdkError.AuthenticationRequired)
        assertFalse(sessionManager.isAuthenticated())
    }
}
