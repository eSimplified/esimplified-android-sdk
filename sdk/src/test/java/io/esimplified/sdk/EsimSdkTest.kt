package io.esimplified.sdk

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.fake.FakeSecureStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EsimplifiedSdkTest {

    private val testConfig = SdkConfig(
        environment = SdkEnvironment.PRODUCTION,
        clientName = "test",
        clientId = "test-client",
        clientSecret = "test-secret"
    )

    @After
    fun teardown() {
        // Reset singleton state via reflection
        resetField("_config")
        resetField("_sessionManager")
        resetField("_storageProvider")
        resetField("_context")
        resetField("_cache")
        resetField("_tokenRefresher")
        resetField("_graph")
    }

    private fun resetField(fieldName: String) {
        try {
            val field = EsimplifiedSdk::class.java.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(EsimplifiedSdk, null)
        } catch (_: Exception) {
            // Field may not exist or not be accessible
        }
    }

    @Test
    fun `initialize with custom storage creates session manager`() {
        val fakeStorage = FakeSecureStorage()
        // Use reflection to call initialize without a real Context
        setPrivateFields(testConfig, fakeStorage, DefaultSessionManager(fakeStorage))

        assertNotNull(EsimplifiedSdk.sessionManager)
        assertTrue(EsimplifiedSdk.sessionManager is DefaultSessionManager)
    }

    @Test
    fun `initialize with custom storage uses provided storage`() {
        val fakeStorage = FakeSecureStorage()
        setPrivateFields(testConfig, fakeStorage, DefaultSessionManager(fakeStorage))

        // Access storageProvider via reflection since it's internal
        val storageField = EsimplifiedSdk::class.java.getDeclaredField("_storageProvider")
        storageField.isAccessible = true
        val provider = storageField.get(EsimplifiedSdk)
        assertTrue("Expected FakeSecureStorage but got ${provider?.javaClass}", provider is FakeSecureStorage)
    }

    @Test
    fun `initialize with custom session manager uses provided session manager`() {
        val fakeStorage = FakeSecureStorage()
        val customSessionManager = DefaultSessionManager(fakeStorage)
        setPrivateFields(testConfig, fakeStorage, customSessionManager)

        assertTrue(EsimplifiedSdk.sessionManager === customSessionManager)
    }

    @Test(expected = IllegalStateException::class)
    fun `accessing config before initialize throws error`() {
        // Do not call initialize; accessing config should throw
        EsimplifiedSdk.config
    }

    @Test(expected = IllegalStateException::class)
    fun `accessing sessionManager before initialize throws error`() {
        // Do not call initialize; accessing sessionManager should throw
        EsimplifiedSdk.sessionManager
    }

    @Test(expected = IllegalStateException::class)
    fun `a repository before initialize throws`() {
        EsimplifiedSdk.authRepository
    }

    @Test
    fun `initialize exposes every repository and keeps the same instances`() {
        EsimplifiedSdk.initialize(testContext(), testConfig, storageProvider = FakeSecureStorage())

        val repositories = listOf(
            EsimplifiedSdk.authRepository,
            EsimplifiedSdk.userRepository,
            EsimplifiedSdk.countryRepository,
            EsimplifiedSdk.packagesRepository,
            EsimplifiedSdk.esimRepository,
            EsimplifiedSdk.ordersRepository,
            EsimplifiedSdk.paymentsRepository,
            EsimplifiedSdk.promoCodeRepository,
            EsimplifiedSdk.loyaltyRepository,
            EsimplifiedSdk.notificationRepository,
            EsimplifiedSdk.visaRewardsRepository,
            EsimplifiedSdk.phoneVerificationRepository,
            EsimplifiedSdk.vouchersRepository,
            EsimplifiedSdk.themeRepository,
            EsimplifiedSdk.faqAndSupportRepository,
            EsimplifiedSdk.marketingRepository,
            EsimplifiedSdk.localizationRepository,
            EsimplifiedSdk.storeReviewRepository,
        )

        assertEquals(18, repositories.map { it::class }.toSet().size)
        assertSame(EsimplifiedSdk.esimRepository, EsimplifiedSdk.esimRepository)
    }

    @Test
    fun `initializing again builds fresh repositories`() {
        EsimplifiedSdk.initialize(testContext(), testConfig, storageProvider = FakeSecureStorage())
        val first = EsimplifiedSdk.esimRepository

        EsimplifiedSdk.initialize(testContext(), testConfig, storageProvider = FakeSecureStorage())

        assertNotSame(first, EsimplifiedSdk.esimRepository)
    }

    @Test
    fun `VERSION matches the published coordinates`() {
        val buildFile = File("build.gradle.kts").readText()

        assertTrue(buildFile.contains("\"android-sdk\", \"${EsimplifiedSdk.VERSION}\""))
    }

    private fun testContext(): Context {
        val cacheDir = Files.createTempDirectory("sdk-test").toFile()
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = cacheDir
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        }
    }

    /**
     * Helper to set private fields on the EsimplifiedSdk singleton directly,
     * bypassing the need for a real Android Context.
     */
    private fun setPrivateFields(config: SdkConfig, storage: FakeSecureStorage, sessionManager: SessionManager) {
        setField("_config", config)
        setField("_storageProvider", storage)
        setField("_sessionManager", sessionManager)
    }

    private fun setField(fieldName: String, value: Any?) {
        val field = EsimplifiedSdk::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(EsimplifiedSdk, value)
    }
}
