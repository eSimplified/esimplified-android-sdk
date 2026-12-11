package io.esimplified.sdk.repository

import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.SdkLogLevel
import io.esimplified.sdk.SdkLogger
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.repository.impl.AuthRepositoryImpl
import io.esimplified.sdk.repository.impl.EsimRepositoryImpl
import io.esimplified.sdk.repository.impl.OrdersRepositoryImpl
import io.esimplified.sdk.repository.impl.UserRepositoryImpl
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import io.esimplified.sdk.network.ApiErrorCode
import io.esimplified.sdk.network.SdkError
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create
import java.time.LocalDateTime

class AuthRepositoryImplTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var fakeStorage: FakeSecureStorage
    private lateinit var sessionManager: DefaultSessionManager
    private lateinit var apiService: ApiService
    private lateinit var authRepository: AuthRepositoryImpl
    private lateinit var userRepository: UserRepositoryImpl
    private lateinit var cache: SdkCache

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()

        fakeStorage = FakeSecureStorage()
        sessionManager = DefaultSessionManager(fakeStorage)
        cache = SdkCache()

        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        val client = OkHttpClient.Builder().build()
        apiService = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/").toString())
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()

        authRepository = AuthRepositoryImpl(apiService, sessionManager, fakeStorage, cache)
        userRepository = UserRepositoryImpl(apiService, sessionManager, fakeStorage)
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
        SdkLog.resetForTesting()
    }

    private fun seedAuthenticatedSession(refreshToken: String, referralCode: String? = null) {
        sessionManager.save(
            Auth.Authenticated(
                user = Customer(id = "user-123", email = "test@example.com", referralCode = referralCode),
                accessToken = "old-access-token",
                refreshToken = refreshToken,
                expires = LocalDateTime.now().plusSeconds(3600)
            )
        )
    }

    @Test
    fun `loginWithRefreshToken preserves the stored refresh token when the backend returns none`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        "access_token": "new-access-token",
                        "expires_in": 3600,
                        "user": { "customer_id": "user-123", "email": "test@example.com" }
                    }
                    """.trimIndent()
                )
        )

        authRepository.loginWithRefreshToken("original-refresh-token")

        assertEquals("original-refresh-token", sessionManager.getRefreshToken())
    }

    @Test
    fun `loginWithRefreshToken adopts a rotated refresh token when the backend returns one`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        "access_token": "new-access-token",
                        "refresh_token": "rotated-refresh-token",
                        "expires_in": 3600,
                        "user": { "customer_id": "user-123", "email": "test@example.com" }
                    }
                    """.trimIndent()
                )
        )

        authRepository.loginWithRefreshToken("original-refresh-token")

        assertEquals("rotated-refresh-token", sessionManager.getRefreshToken())
    }

    private fun simulateInterceptorRotationDuringPreferencesCall(tokenResponseBody: String) {
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("auth/token") -> MockResponse()
                        .setResponseCode(200)
                        .setBody(tokenResponseBody)

                    path.contains("customer/preferences") -> {
                        val current = sessionManager.getAuthState()
                        if (current is Auth.Authenticated) {
                            sessionManager.save(
                                current.copy(
                                    accessToken = "interceptor-rotated-access-token",
                                    refreshToken = "interceptor-rotated-refresh-token"
                                )
                            )
                        }
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{ "customer_id": "user-123", "loyalty_provider": "mokafaa" }""")
                    }

                    path.contains("api/v2/customer/") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{ "customer_id": "user-123", "email": "test@example.com" }""")

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test
    fun `a login refused for an unverified email carries the oauth error and is recognised`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"Email not verified, new verification email sent."}""")
        )

        val failure = runCatching { authRepository.login("test@example.com", "password") }
            .exceptionOrNull() as SdkError.ApiError

        assertEquals(400, failure.statusCode)
        assertEquals("invalid_grant", failure.apiCode)
        assertEquals("Email not verified, new verification email sent.", failure.message)
        assertTrue(failure.isEmailNotVerified)
    }

    @Test
    fun `a dedicated email not verified code is recognised`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":"email_not_verified","error_description":"Verify your email."}""")
        )

        val failure = runCatching { authRepository.login("test@example.com", "password") }
            .exceptionOrNull() as SdkError.ApiError

        assertTrue(failure.hasApiCode(ApiErrorCode.EMAIL_NOT_VERIFIED))
        assertTrue(failure.isEmailNotVerified)
    }

    @Test
    fun `a wrong password is not an unverified email`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"Invalid credentials given."}""")
        )

        val failure = runCatching { authRepository.login("test@example.com", "password") }
            .exceptionOrNull() as SdkError.ApiError

        assertEquals("invalid_grant", failure.apiCode)
        assertFalse(failure.isEmailNotVerified)
    }

    @Test
    fun `login reads loyalty fields from the auth response without calling preferences`() = runTest {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        "access_token": "login-access-token",
                        "refresh_token": "login-refresh-token",
                        "expires_in": 3600,
                        "user": {
                            "customer_id": "user-123",
                            "email": "test@example.com",
                            "loyalty_provider": "mokafaa",
                            "mokafaa_enrollment": { "state": "completed", "session_expires_at": null }
                        }
                    }
                    """.trimIndent()
                )
        )

        val user = authRepository.login("test@example.com", "password").user!!

        assertEquals(1, mockWebServer.requestCount)
        assertEquals("mokafaa", user.loyaltyProvider)
        assertEquals("completed", user.mokafaaEnrollment?.state)
        val savedUser = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("mokafaa", savedUser.loyaltyProvider)
        assertEquals("completed", savedUser.mokafaaEnrollment?.state)
        assertEquals("login-refresh-token", sessionManager.getRefreshToken())
    }

    @Test
    fun `loginWithRefreshToken reads loyalty fields from the auth response without calling preferences`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        "access_token": "new-access-token",
                        "refresh_token": "rotated-refresh-token",
                        "expires_in": 3600,
                        "user": {
                            "customer_id": "user-123",
                            "email": "test@example.com",
                            "loyalty_provider": "mokafaa",
                            "mokafaa_enrollment": { "state": "pending", "session_expires_at": "2026-08-12T10:00:00Z" }
                        }
                    }
                    """.trimIndent()
                )
        )

        authRepository.loginWithRefreshToken("original-refresh-token")

        assertEquals(1, mockWebServer.requestCount)
        assertEquals("rotated-refresh-token", sessionManager.getRefreshToken())
        val savedUser = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("mokafaa", savedUser.loyaltyProvider)
        assertEquals("pending", savedUser.mokafaaEnrollment?.state)
        assertEquals("2026-08-12T10:00:00Z", savedUser.mokafaaEnrollment?.sessionExpiresAt)
    }

    @Test
    fun `updateProfile can send a phone number on its own`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com" }"""
        )

        userRepository.updateProfile(phoneNumber = "+27831234567")

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"phone_number\":\"+27831234567\""))
        assertFalse(body.contains("\"password\""))
        assertFalse(body.contains("\"new_email\""))
        assertEquals(
            "+27831234567",
            (sessionManager.getAuthState() as Auth.Authenticated).user.phoneNumber
        )
    }

    @Test
    fun `updateProfile keeps the saved phone number when a blank one is passed`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com", "phone_number": "+27830000000" }"""
        )

        userRepository.updateProfile(firstName = "Kieran", phoneNumber = "")

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertFalse(body.contains("phone_number"))
        assertEquals(
            "+27830000000",
            (sessionManager.getAuthState() as Auth.Authenticated).user.phoneNumber
        )
    }

    @Test
    fun `updateProfile keeps the saved phone number for a blank one when the profile refresh fails`() = runTest {
        sessionManager.save(
            Auth.Authenticated(
                user = Customer(id = "user-123", email = "test@example.com", phoneNumber = "+27830000000"),
                accessToken = "old-access-token",
                refreshToken = "original-refresh-token",
                expires = LocalDateTime.now().plusSeconds(3600)
            )
        )
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().contains("customer/edit")) {
                    MockResponse().setResponseCode(200).setBody("""{"updated": true, "success": true}""")
                } else {
                    MockResponse().setResponseCode(500)
                }
        }

        userRepository.updateProfile(firstName = "Kieran", phoneNumber = "")

        val user = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("+27830000000", user.phoneNumber)
        assertEquals("Kieran", user.firstName)
    }

    @Test
    fun `updateProfile sends only the fields it was given`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com" }"""
        )

        userRepository.updateProfile(phoneNumber = "+27831234567")

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertEquals("""{"phone_number":"+27831234567"}""", body)
    }

    @Test
    fun `updateProfile sends the iOS body when only the number changed`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com" }"""
        )

        userRepository.updateProfile(
            email = "test@example.com",
            firstName = "Kieran",
            lastName = "Tester",
            phoneNumber = "+27831234567",
            password = "secret",
        )

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertEquals(
            """{"password":"secret","first_name":"Kieran","last_name":"Tester","phone_number":"+27831234567"}""",
            body,
        )
    }

    @Test
    fun `updateProfile leaves out an unchanged number and the password of a provider account`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com" }"""
        )

        userRepository.updateProfile(
            email = "new@example.com",
            firstName = "Kieran",
            lastName = "Tester",
            phoneNumber = "",
            password = "",
        )

        val body = mockWebServer.takeRequest().body.readUtf8()
        assertEquals("""{"first_name":"Kieran","last_name":"Tester","new_email":"new@example.com"}""", body)
    }

    @Test
    fun `updateProfile leaves the stored email alone when none is supplied`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com" }"""
        )

        userRepository.updateProfile(firstName = "Kieran")

        assertEquals(
            "test@example.com",
            (sessionManager.getAuthState() as Auth.Authenticated).user.email
        )
    }

    @Test
    fun `fetchProfile does not clobber a refresh token rotated during the request`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        simulateInterceptorRotationDuringPreferencesCall(tokenResponseBody = "{}")

        userRepository.fetchProfile()

        assertEquals("interceptor-rotated-refresh-token", sessionManager.getRefreshToken())
    }

    private fun serveProfile(profileBody: String, preferencesBody: String = """{ "customer_id": "user-123" }""") {
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("customer/preferences") -> MockResponse()
                        .setResponseCode(200)
                        .setBody(preferencesBody)

                    path.contains("customer/edit") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"updated": true, "success": true}""")

                    path.contains("api/v2/customer/") -> MockResponse()
                        .setResponseCode(200)
                        .setBody(profileBody)

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test
    fun `fetchProfile throws AuthenticationRequired when no customer is signed in`() = runTest {
        serveProfile("""{ "customer_id": "user-123" }""")

        val error = runCatching { userRepository.fetchProfile() }.exceptionOrNull()

        assertTrue(error is SdkError.AuthenticationRequired)
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `cancelling fetchProfile while preferences load does not save the profile`() = runBlocking {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        val preferencesRequested = CountDownLatch(1)
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("customer/preferences") -> {
                        preferencesRequested.countDown()
                        MockResponse().setResponseCode(200).setBody("{}").setBodyDelay(2, TimeUnit.SECONDS)
                    }
                    path.contains("api/v2/customer/") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{ "customer_id": "user-123", "email": "fresh@example.com" }""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val job = launch(Dispatchers.IO) { userRepository.fetchProfile() }
        assertTrue(preferencesRequested.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals(
            "test@example.com",
            (sessionManager.getAuthState() as Auth.Authenticated).user.email
        )
    }

    @Test
    fun `fetchProfile requests the customer endpoint with a trailing slash`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile("""{ "customer_id": "user-123", "referral_code": "FETCH1" }""")

        val user = userRepository.fetchProfile()

        assertEquals("FETCH1", user.referralCode)
        val paths = (1..mockWebServer.requestCount).map { mockWebServer.takeRequest().path }
        assertTrue(paths.contains("/api/v2/customer/"))
    }

    @Test
    fun `fetchProfile reads a unique_referral_code payload into the referral code`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile("""{ "customer_id": "user-123", "unique_referral_code": "ALIAS9" }""")

        assertEquals("ALIAS9", userRepository.fetchProfile().referralCode)
        assertEquals(
            "ALIAS9",
            (sessionManager.getAuthState() as Auth.Authenticated).user.referralCode
        )
    }

    @Test
    fun `fetchProfile keeps the session referral code when the payload carries neither key`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token", referralCode = "KEEPME")
        serveProfile("""{ "customer_id": "user-123", "email": "test@example.com" }""")

        assertEquals("KEEPME", userRepository.fetchProfile().referralCode)
        assertEquals(
            "KEEPME",
            (sessionManager.getAuthState() as Auth.Authenticated).user.referralCode
        )
    }

    @Test
    fun `fetchProfile keeps the loyalty provider merge`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            profileBody = """{ "customer_id": "user-123", "referral_code": "LEGACY1" }""",
            preferencesBody = """{ "customer_id": "user-123", "loyalty_provider": "mokafaa" }"""
        )

        val user = userRepository.fetchProfile()

        assertEquals("LEGACY1", user.referralCode)
        assertEquals("mokafaa", user?.loyaltyProvider)
    }

    @Test
    fun `updatePreferences leaves the session customer holding the referral code`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            profileBody = """
                {
                    "customer_id": "user-123",
                    "referral_code": "AFTERPATCH",
                    "signed_in_with_provider": true,
                    "receive_marketing_email": false
                }
            """.trimIndent(),
            preferencesBody = """{ "customer_id": "user-123", "unique_referral_code": "AFTERPATCH" }"""
        )

        val returned = userRepository.updatePreferences(
            preferredLanguage = "ar",
            preferredCurrency = "SAR"
        )

        assertEquals("AFTERPATCH", returned.referralCode)
        assertEquals("ar", returned.preferredLanguage)
        assertEquals("SAR", returned.preferredCurrency)
        val savedUser = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("AFTERPATCH", savedUser.referralCode)
        assertEquals(true, savedUser.signedInWithProvider)
        assertEquals(false, savedUser.receiveMarketingEmail)
        assertEquals("ar", savedUser.preferredLanguage)
        assertEquals("SAR", savedUser.preferredCurrency)
    }

    @Test
    fun `updatePreferences falls back to language and currency when the re-fetch fails`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token", referralCode = "FALLBACK")
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("customer/preferences") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{ "customer_id": "user-123", "unique_referral_code": "FALLBACK" }""")

                    else -> MockResponse().setResponseCode(500)
                }
            }
        }

        userRepository.updatePreferences(preferredLanguage = "fr", preferredCurrency = "EUR")

        val savedUser = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("fr", savedUser.preferredLanguage)
        assertEquals("EUR", savedUser.preferredCurrency)
        assertEquals("FALLBACK", savedUser.referralCode)
    }

    @Test
    fun `updateProfile re-fetches the full profile after a partial edit response`() = runTest {
        seedAuthenticatedSession(refreshToken = "original-refresh-token")
        serveProfile(
            """{ "customer_id": "user-123", "email": "test@example.com", "referral_code": "EDIT7" }"""
        )

        userRepository.updateProfile(firstName = "Kieran")

        val savedUser = (sessionManager.getAuthState() as Auth.Authenticated).user
        assertEquals("EDIT7", savedUser.referralCode)
        assertEquals("Kieran", savedUser.firstName)
    }

    // region Google sign-in
    @Test
    fun `signInWithGoogle reports a newly created account and saves the session`() = runTest {
        enqueueGoogleSignIn(newUser = true)

        val response = googleSignInResponse()

        assertEquals(true, response.newUser)
        assertEquals("user-123", response.user?.id)
        assertEquals("google-access-token", sessionManager.getAccessToken())
    }

    @Test
    fun `signInWithGoogle leaves newUser null for an existing account`() = runTest {
        enqueueGoogleSignIn(newUser = null)

        assertEquals(null, googleSignInResponse().newUser)
    }

    @Test
    fun `the sign-in response never prints its tokens`() = runTest {
        enqueueGoogleSignIn(newUser = true)

        val printed = googleSignInResponse().toString()

        assertFalse(printed.contains("google-access-token"))
        assertFalse(printed.contains("google-refresh-token"))
        assertTrue(printed.contains("newUser=true"))
    }

    @Test
    fun `signInWithGoogle returns the customer inside the response and saves the session`() = runTest {
        enqueueGoogleSignIn(newUser = true)

        val response = authRepository.signInWithGoogle(
            email = "test@example.com",
            firstName = "Test",
            lastName = "User",
            fullName = "Test User",
            phoneNumber = "",
            providerAccountId = "google-account",
            idToken = "google-id-token",
        )

        assertEquals("user-123", response.user?.id)
        assertEquals("google-access-token", sessionManager.getAccessToken())
    }

    @Test
    fun `a Google sign-in the backend refuses fails with its status and saves no session`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"Google token is not valid."}""")
        )

        val failure = runCatching { googleSignInResponse() }.exceptionOrNull() as SdkError.ApiError

        assertEquals(400, failure.statusCode)
        assertFalse(sessionManager.isAuthenticated())
    }

    @Test
    fun `a Google sign-in answer with no access token fails and saves no session`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"user": { "customer_id": "user-123", "email": "test@example.com" }}""")
        )

        assertTrue(runCatching { googleSignInResponse() }.exceptionOrNull() is SdkError.ApiError)
        assertFalse(sessionManager.isAuthenticated())
    }

    private suspend fun googleSignInResponse() = authRepository.signInWithGoogle(
        email = "test@example.com",
        firstName = "Test",
        lastName = "User",
        fullName = "Test User",
        phoneNumber = "",
        providerAccountId = "google-account",
        idToken = "google-id-token",
    )

    private fun enqueueGoogleSignIn(newUser: Boolean?) {
        val newUserField = newUser?.let { """"new_user": $it,""" }.orEmpty()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        $newUserField
                        "access_token": "google-access-token",
                        "refresh_token": "google-refresh-token",
                        "expires_in": 3600,
                        "user": { "customer_id": "user-123", "email": "test@example.com" }
                    }
                    """.trimIndent()
                )
        )
    }
    // endregion

    // region Logout
    @Test
    fun `logout clears the cached eSIM list so the next customer is not served the previous one's`() = runTest {
        seedAuthenticatedSession(refreshToken = "first-user-refresh-token")
        enqueueEsimList(iccid = "first-user-iccid")
        val esimRepository = EsimRepositoryImpl(apiService, cache)
        assertEquals("first-user-iccid", esimRepository.getActiveEsims().single().iccid)

        authRepository.logout()

        enqueueEsimList(iccid = "second-user-iccid")
        assertEquals("second-user-iccid", esimRepository.getActiveEsims().single().iccid)
        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `logout clears the cached order history so the next customer is not served the previous one's`() = runTest {
        seedAuthenticatedSession(refreshToken = "first-user-refresh-token")
        enqueueOrderHistory(orderNumber = 111)
        val ordersRepository = OrdersRepositoryImpl(apiService, cache)
        assertEquals(111, ordersRepository.getOrderHistory().single().orderNumber)

        authRepository.logout()

        enqueueOrderHistory(orderNumber = 222)
        assertEquals(222, ordersRepository.getOrderHistory().single().orderNumber)
        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `logout leaves the session unauthenticated`() = runTest {
        seedAuthenticatedSession(refreshToken = "first-user-refresh-token")

        authRepository.logout()

        assertFalse(sessionManager.isAuthenticated())
        assertEquals(Auth.Unauthenticated, sessionManager.getAuthState())
    }

    private fun enqueueEsimList(iccid: String) {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"count":1,"results":[{"iccid":"$iccid","esim_name":null}]}""")
        )
    }

    private fun enqueueOrderHistory(orderNumber: Int) {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """{"count":1,"results":[{"order_number":$orderNumber,"final_price":"10.00",""" +
                        """"purchase_price":"10.00","discount_amount":"0.00","package_type_id":1}]}"""
                )
        )
    }
    // endregion


    // region Logging
    @Test
    fun `the login path never logs the customer's email address`() = runTest {
        val lines = mutableListOf<String>()
        SdkLog.delegate = SdkLogger { _: SdkLogLevel, message: String, _: Throwable? -> lines += message }

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                        "access_token": "an-access-token",
                        "refresh_token": "a-refresh-token",
                        "expires_in": 3600,
                        "user": { "customer_id": "user-123", "email": "private@example.com" }
                    }
                    """.trimIndent()
                )
        )

        authRepository.login("private@example.com", "hunter2")

        assertTrue("Expected the login path to log something", lines.isNotEmpty())
        assertFalse(lines.any { it.contains("private@example.com") })
        assertFalse(lines.any { it.contains("hunter2") })
        assertFalse(lines.any { it.contains("an-access-token") })
        assertFalse(lines.any { it.contains("a-refresh-token") })
    }

    @Test
    fun `a rejected login logs the status code but not the response body`() = runTest {
        val lines = mutableListOf<String>()
        SdkLog.delegate = SdkLogger { _: SdkLogLevel, message: String, _: Throwable? -> lines += message }

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"detail":"No active account found with private@example.com"}""")
        )

        runCatching { authRepository.login("private@example.com", "hunter2") }

        assertTrue(lines.any { it.contains("401") })
        assertFalse(lines.any { it.contains("private@example.com") })
    }

    @Test
    fun `forgotPassword succeeds when the backend confirms with a message`() = runTest {
        val confirmation = "If your email is registered, a password reset link will be sent. Please check your email."
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"customer_id":null,"email":"test@example.com","detail":"$confirmation"}""")
        )

        val response = authRepository.forgotPassword("test@example.com")

        assertEquals("test@example.com", response.email)
        assertEquals(confirmation, response.detail)
    }

    @Test
    fun `forgotPassword fails when the backend rejects the request`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(400).setBody("""{"detail":"Enter a valid email address."}""")
        )

        val failure = runCatching { authRepository.forgotPassword("not-an-email") }.exceptionOrNull()

        assertTrue(failure is SdkError.ApiError)
        assertEquals(400, (failure as SdkError.ApiError).statusCode)
    }
    // endregion

}
