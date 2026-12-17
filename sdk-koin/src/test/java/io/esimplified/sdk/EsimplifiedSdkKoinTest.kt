package io.esimplified.sdk

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import io.esimplified.sdk.auth.SecureStorageProvider
import io.esimplified.sdk.repository.AuthRepository
import io.esimplified.sdk.repository.CountryRepository
import io.esimplified.sdk.repository.EsimRepository
import io.esimplified.sdk.repository.FaqAndSupportRepository
import io.esimplified.sdk.repository.LocalizationRepository
import io.esimplified.sdk.repository.LoyaltyRepository
import io.esimplified.sdk.repository.MarketingRepository
import io.esimplified.sdk.repository.NotificationRepository
import io.esimplified.sdk.repository.OrdersRepository
import io.esimplified.sdk.repository.PackagesRepository
import io.esimplified.sdk.repository.PaymentsRepository
import io.esimplified.sdk.repository.PhoneVerificationRepository
import io.esimplified.sdk.repository.PromoCodeRepository
import io.esimplified.sdk.repository.StoreReviewRepository
import io.esimplified.sdk.repository.ThemeRepository
import io.esimplified.sdk.repository.UserRepository
import io.esimplified.sdk.repository.VisaRewardsRepository
import io.esimplified.sdk.repository.VouchersRepository
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import java.io.File
import java.nio.file.Files

class EsimplifiedSdkKoinTest {

    private class MemoryStorage : SecureStorageProvider {
        private val values = HashMap<String, Any?>()
        override fun secureLoad(key: String, default: String): String = values[key] as? String ?: default
        override fun secureSave(value: String, forKey: String) { values[forKey] = value }
        override fun clearSecureStorage() = values.clear()
        @Suppress("UNCHECKED_CAST")
        override fun <T> load(key: String, default: T): T = values[key] as? T ?: default
        override fun <T> save(value: T, forKey: String) { values[forKey] = value }
    }

    @Test
    fun `the module gives the same 18 repositories the SDK exposes`() {
        EsimplifiedSdk.initialize(
            testContext(),
            SdkConfig(
                environment = SdkEnvironment.PRODUCTION,
                clientName = "test",
                clientId = "test-client",
                clientSecret = "test-secret",
            ),
            storageProvider = MemoryStorage(),
        )
        val koin = koinApplication { modules(EsimplifiedSdk.koinModule()) }.koin

        assertSame(EsimplifiedSdk.authRepository, koin.get<AuthRepository>())
        assertSame(EsimplifiedSdk.userRepository, koin.get<UserRepository>())
        assertSame(EsimplifiedSdk.countryRepository, koin.get<CountryRepository>())
        assertSame(EsimplifiedSdk.packagesRepository, koin.get<PackagesRepository>())
        assertSame(EsimplifiedSdk.esimRepository, koin.get<EsimRepository>())
        assertSame(EsimplifiedSdk.ordersRepository, koin.get<OrdersRepository>())
        assertSame(EsimplifiedSdk.paymentsRepository, koin.get<PaymentsRepository>())
        assertSame(EsimplifiedSdk.promoCodeRepository, koin.get<PromoCodeRepository>())
        assertSame(EsimplifiedSdk.loyaltyRepository, koin.get<LoyaltyRepository>())
        assertSame(EsimplifiedSdk.notificationRepository, koin.get<NotificationRepository>())
        assertSame(EsimplifiedSdk.visaRewardsRepository, koin.get<VisaRewardsRepository>())
        assertSame(EsimplifiedSdk.phoneVerificationRepository, koin.get<PhoneVerificationRepository>())
        assertSame(EsimplifiedSdk.vouchersRepository, koin.get<VouchersRepository>())
        assertSame(EsimplifiedSdk.themeRepository, koin.get<ThemeRepository>())
        assertSame(EsimplifiedSdk.faqAndSupportRepository, koin.get<FaqAndSupportRepository>())
        assertSame(EsimplifiedSdk.marketingRepository, koin.get<MarketingRepository>())
        assertSame(EsimplifiedSdk.localizationRepository, koin.get<LocalizationRepository>())
        assertSame(EsimplifiedSdk.storeReviewRepository, koin.get<StoreReviewRepository>())
    }

    @Test
    fun `the module follows the SDK when it is initialized again`() {
        val config = SdkConfig(
            environment = SdkEnvironment.PRODUCTION,
            clientName = "test",
            clientId = "test-client",
            clientSecret = "test-secret",
        )
        EsimplifiedSdk.initialize(testContext(), config, storageProvider = MemoryStorage())
        val koin = koinApplication { modules(EsimplifiedSdk.koinModule()) }.koin
        val first = koin.get<EsimRepository>()

        EsimplifiedSdk.initialize(testContext(), config, storageProvider = MemoryStorage())

        assertNotSame(first, koin.get<EsimRepository>())
        assertSame(EsimplifiedSdk.esimRepository, koin.get<EsimRepository>())
        assertSame(EsimplifiedSdk.authRepository, koin.get<AuthRepository>())
    }

    private fun testContext(): Context {
        val cacheDir = Files.createTempDirectory("sdk-koin-test").toFile()
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = cacheDir
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        }
    }
}
