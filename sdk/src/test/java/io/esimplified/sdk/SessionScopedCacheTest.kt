package io.esimplified.sdk

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.cacheOwner
import io.esimplified.sdk.di.SdkGraph
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.repository.impl.AuthRepositoryImpl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime

class SessionScopedCacheTest {

    private class AppSessionManager : SessionManager {
        var state: Auth = Auth.Unauthenticated
        override fun isAuthenticated(): Boolean = state is Auth.Authenticated
        override fun getAccessToken(): String = (state as? Auth.Authenticated)?.accessToken.orEmpty()
        override fun getRefreshToken(): String = (state as? Auth.Authenticated)?.refreshToken.orEmpty()
        override fun getAuthState(): Auth = state
        override fun save(auth: Auth) {
            state = auth
        }
    }

    private val session = DefaultSessionManager(FakeSecureStorage())
    private val cache = SdkCache(owner = { session.cacheOwner() })
    private var server: MockWebServer? = null

    @After
    fun teardown() {
        server?.shutdown()
        listOf("_config", "_sessionManager", "_storageProvider", "_context", "_cache", "_tokenRefresher", "_graph")
            .forEach { name ->
                EsimplifiedSdk::class.java.getDeclaredField(name).apply { isAccessible = true }.set(EsimplifiedSdk, null)
            }
    }

    // region The cache belongs to one customer
    @Test
    fun `a session saved for another customer drops the previous customer's cached reads`() {
        session.save(authenticated("user-a"))
        cache.set(ESIMS_KEY, "esims of user-a")

        session.save(authenticated("user-b"))

        assertNull(cache.get<String>(ESIMS_KEY))
        assertNull(cache.getExpired<String>(ESIMS_KEY))
    }

    @Test
    fun `a session that ends through onAuthenticationFailed drops the cached reads`() {
        session.save(authenticated("user-a"))
        cache.set(ESIMS_KEY, "esims of user-a")

        session.onAuthenticationFailed()

        assertNull(cache.getExpired<String>(ESIMS_KEY))
    }

    @Test
    fun `new tokens for the same customer keep the cached reads`() {
        session.save(authenticated("user-a"))
        cache.set(ESIMS_KEY, "esims of user-a")

        session.save(authenticated("user-a", accessToken = "renewed"))

        assertEquals("esims of user-a", cache.get<String>(ESIMS_KEY))
    }

    @Test
    fun `a read that started for one customer is not stored for the next`() {
        session.save(authenticated("user-a"))
        val startedAt = cache.invalidationCount(ESIMS_KEY)

        session.save(authenticated("user-b"))
        cache.setUnlessInvalidatedSince(startedAt, ESIMS_KEY, "esims of user-a")

        assertNull(cache.getExpired<String>(ESIMS_KEY))
    }
    // endregion

    // region Session ends inside the SDK
    @Test
    fun `deleteProfile clears the cached reads once the account is deleted`() = runBlocking {
        val unscopedCache = SdkCache()
        unscopedCache.set(ESIMS_KEY, "esims of user-a")
        enqueue(MockResponse().setResponseCode(200).setBody("""{"deleted":true}"""))

        authRepository(unscopedCache).deleteProfile()

        assertNull(unscopedCache.getExpired<String>(ESIMS_KEY))
    }

    @Test
    fun `a failed deleteProfile keeps the cached reads`() = runBlocking {
        val unscopedCache = SdkCache()
        unscopedCache.set(ESIMS_KEY, "esims of user-a")
        enqueue(MockResponse().setResponseCode(500))

        runCatching { authRepository(unscopedCache).deleteProfile() }

        assertEquals("esims of user-a", unscopedCache.getExpired<String>(ESIMS_KEY))
    }

    @Test
    fun `a rejected loginWithRefreshToken leaves nothing cached`() = runBlocking {
        session.save(authenticated("user-a"))
        cache.set(ESIMS_KEY, "esims of user-a")
        enqueue(MockResponse().setResponseCode(401))

        runCatching { authRepository(cache).loginWithRefreshToken("stale") }

        assertNull(cache.getExpired<String>(ESIMS_KEY))
    }
    // endregion

    // region Wiring
    @Test
    fun `the SDK's cache follows the default session`() {
        EsimplifiedSdk.initialize(testContext(), testConfig, storageProvider = FakeSecureStorage())
        EsimplifiedSdk.sessionManager.save(authenticated("user-a"))
        EsimplifiedSdk.cache.set(ESIMS_KEY, "esims of user-a")

        EsimplifiedSdk.sessionManager.save(authenticated("user-b"))

        assertNull(EsimplifiedSdk.cache.getExpired<String>(ESIMS_KEY))
    }

    @Test
    fun `the SDK's cache follows an app's own session manager changed outside the SDK`() {
        val appSession = AppSessionManager().apply { state = authenticated("user-a") }
        EsimplifiedSdk.initialize(
            testContext(),
            testConfig,
            storageProvider = FakeSecureStorage(),
            sessionManager = appSession,
        )
        EsimplifiedSdk.cache.set(ESIMS_KEY, "esims of user-a")

        appSession.state = authenticated("user-b")

        assertNull(EsimplifiedSdk.cache.getExpired<String>(ESIMS_KEY))
    }
    // endregion

    // region Nothing a customer fetched is written to disk
    @Test
    fun `a response the server lets clients cache is not written to disk`() {
        val context = testContext()
        repeat(2) {
            enqueue(
                MockResponse()
                    .setHeader("ETag", "\"v1\"")
                    .setHeader("Vary", "Accept, Authorization")
                    .setBody("""{"customer_id":"user-a","first_name":"ONLY-FOR-USER-A"}""")
            )
        }
        session.save(authenticated("user-a", accessToken = "access-of-user-a"))
        val config = SdkConfig.forTesting(server!!.url("/").toString().trimEnd('/'))
        val graph = SdkGraph(context, config, session, FakeSecureStorage(), cache, null)

        val profile = runBlocking { graph.userRepository.fetchProfile() }

        assertEquals("ONLY-FOR-USER-A", profile.firstName)
        assertEquals(
            "access token on disk=false response on disk=false",
            "access token on disk=${context.cacheDir.holds("access-of-user-a")}" +
                " response on disk=${context.cacheDir.holds("ONLY-FOR-USER-A")}",
        )
    }

    @Test
    fun `an http cache left by an earlier version is deleted when the SDK starts`() {
        val context = testContext()
        val left = File(context.cacheDir, "esimplified_http_cache").apply { mkdirs() }
        File(left, "journal").writeText("libcore.io.DiskLruCache")
        File(left, "0a1b2c.1").writeText("esims of an earlier customer")

        SdkGraph(context, SdkConfig.forTesting("http://localhost"), session, FakeSecureStorage(), cache, null)

        assertFalse(left.exists())
    }

    @Test
    fun `a cache folder that cannot be reached does not stop the SDK from starting`() {
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = throw SecurityException("no cache folder")
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        }

        val graph = SdkGraph(context, SdkConfig.forTesting("http://localhost"), session, FakeSecureStorage(), cache, null)

        assertNotNull(graph.userRepository)
    }

    private fun File.holds(text: String): Boolean =
        walkTopDown().filter { it.isFile }.any { text in it.readText(Charsets.ISO_8859_1) }
    // endregion

    private val testConfig = SdkConfig(
        environment = SdkEnvironment.PRODUCTION,
        clientName = "test",
        clientId = "test-client",
        clientSecret = "test-secret",
    )

    private fun enqueue(response: MockResponse) {
        val started = server ?: MockWebServer().also { it.start(); server = it }
        started.enqueue(response)
    }

    private fun authRepository(cache: SdkCache): AuthRepositoryImpl {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        val apiService: ApiService = Retrofit.Builder()
            .baseUrl(server!!.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()
        return AuthRepositoryImpl(apiService, session, FakeSecureStorage(), cache)
    }

    private fun authenticated(userId: String, accessToken: String = "access") = Auth.Authenticated(
        user = Customer(id = userId, email = "$userId@example.com"),
        expires = LocalDateTime.now().plusHours(1),
        accessToken = accessToken,
        refreshToken = "refresh",
    )

    private fun testContext(): Context {
        val cacheDir = Files.createTempDirectory("sdk-test").toFile()
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = cacheDir
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        }
    }

    private companion object {
        const val ESIMS_KEY = "esims_false_legacyunset_primaryany_qrfalse"
    }
}
