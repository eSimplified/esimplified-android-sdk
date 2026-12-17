package io.esimplified.sdk.repository

import io.esimplified.sdk.model.AssignedEsim
import io.esimplified.sdk.model.CheckStockResponse
import io.esimplified.sdk.model.ContentDocument
import io.esimplified.sdk.model.Country
import io.esimplified.sdk.model.Destination
import io.esimplified.sdk.model.Faq
import io.esimplified.sdk.model.KredsLoyaltyBalanceResponse
import io.esimplified.sdk.model.KredsQuoteResponse
import io.esimplified.sdk.model.MokafaaOtpInitiateResponse
import io.esimplified.sdk.model.MokafaaOtpPurpose
import io.esimplified.sdk.model.MokafaaOtpValidateResponse
import io.esimplified.sdk.model.OrderDetail
import io.esimplified.sdk.model.OrderHistoryItem
import io.esimplified.sdk.model.OrdersPage
import io.esimplified.sdk.model.PackagePlan
import io.esimplified.sdk.model.PackagesPage
import io.esimplified.sdk.model.RatingApiResponse
import io.esimplified.sdk.model.ThemeDestination
import io.esimplified.sdk.model.ThemePage
import io.esimplified.sdk.network.SdkError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import kotlin.time.Duration

class ResultTwinDefaultsTest {

    private var failure: Throwable = UnknownHostException("api")

    private fun fail(): Nothing = throw failure

    private val countries = object : CountryRepository {
        override suspend fun getCountries(forceRefresh: Boolean, cacheTTL: Duration): List<Country> = fail()
        override suspend fun getPopularCountries(forceRefresh: Boolean, cacheTTL: Duration): List<Country> = fail()
        override suspend fun search(query: String): List<Country> = fail()
    }

    private val esims = object : EsimRepository {
        override suspend fun getEsims(
            showLegacy: Boolean?,
            isPrimary: Boolean?,
            forceRefresh: Boolean,
            cacheTTL: Duration,
            includeBase64QrCode: Boolean,
        ): List<AssignedEsim> = fail()
        override suspend fun getActiveEsims(
            showLegacy: Boolean?,
            isPrimary: Boolean?,
            forceRefresh: Boolean,
            cacheTTL: Duration,
            includeBase64QrCode: Boolean,
        ): List<AssignedEsim> = fail()
        override suspend fun getArchivedEsims(
            showLegacy: Boolean?,
            isPrimary: Boolean?,
            forceRefresh: Boolean,
            cacheTTL: Duration,
            includeBase64QrCode: Boolean,
        ): List<AssignedEsim> = fail()
        override suspend fun getEsimByIccid(
            iccid: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
            includeBase64QrCode: Boolean,
        ): AssignedEsim = fail()
        override suspend fun updateEsim(
            iccid: String,
            name: String?,
            isAutoTopUp: Boolean?,
            isArchived: Boolean?,
            isPrimary: Boolean?,
        ) = Unit
    }

    private val packages = object : PackagesRepository {
        override suspend fun getTopUpPackages(iccid: String, forceRefresh: Boolean, cacheTTL: Duration): List<PackagePlan> =
            fail()
        override suspend fun getPackagesPage(
            destination: Destination,
            forceRefresh: Boolean,
            cacheTTL: Duration,
            promoCode: String?,
        ): PackagesPage = fail()
        override suspend fun checkStock(packageTypeId: Int, forceRefresh: Boolean, cacheTTL: Duration): CheckStockResponse =
            fail()
    }

    private val orders = object : OrdersRepository {
        override suspend fun getOrderHistory(
            withLoyaltyPoints: Boolean,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): List<OrderHistoryItem> = fail()
        override suspend fun getOrderDetails(orderUuid: String, forceRefresh: Boolean, cacheTTL: Duration): OrderDetail =
            fail()
        override suspend fun getOrdersPage(
            limit: Int,
            offset: Int,
            withLoyaltyPoints: Boolean,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): OrdersPage = fail()
        override suspend fun getOrdersPageResult(
            limit: Int,
            offset: Int,
            withLoyaltyPoints: Boolean,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): RepositoryResult<OrdersPage> = RepositoryResult(OrdersPage())
        override suspend fun getOrderInvoice(orderUuid: String): ByteArray = fail()
        override suspend fun trackOrder(orderUuid: String) = Unit
    }

    private val loyalty = object : LoyaltyRepository {
        override suspend fun getLoyaltyBalance(forceRefresh: Boolean, cacheTTL: Duration): KredsLoyaltyBalanceResponse =
            fail()
        override suspend fun getKredsQuote(packageTypeId: Int, loyaltyPointsAmount: Double): KredsQuoteResponse = fail()
        override suspend fun getMokafaaQuote(packageTypeId: Int, loyaltyPointsToUse: Int): KredsQuoteResponse = fail()
        override suspend fun initiateMokafaaOtp(purpose: MokafaaOtpPurpose, platform: String): MokafaaOtpInitiateResponse =
            fail()
        override suspend fun validateMokafaaOtp(
            sessionId: String,
            otp: String,
            points: Int?,
            packageTypeId: Int?,
        ): MokafaaOtpValidateResponse = fail()
    }

    private val faqs = object : FaqAndSupportRepository {
        override suspend fun fetchDestinationFaqs(
            countryNameSlug: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): List<Faq> = fail()
        override suspend fun fetchTerms(language: String, forceRefresh: Boolean, cacheTTL: Duration): ContentDocument = fail()
        override suspend fun fetchPrivacy(language: String, forceRefresh: Boolean, cacheTTL: Duration): ContentDocument =
            fail()
        override suspend fun fetchFaqs(language: String, forceRefresh: Boolean, cacheTTL: Duration): ContentDocument = fail()
        override suspend fun fetchTermsResult(
            language: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): RepositoryResult<ContentDocument?> = RepositoryResult(null)
        override suspend fun fetchPrivacyResult(
            language: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): RepositoryResult<ContentDocument?> = RepositoryResult(null)
        override suspend fun fetchFaqsResult(
            language: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): RepositoryResult<ContentDocument?> = RepositoryResult(null)
    }

    private val themes = object : ThemeRepository {
        override suspend fun fetchPageTheme(page: String, forceRefresh: Boolean, cacheTTL: Duration): ThemePage? = fail()
        override suspend fun fetchDestinationTheme(
            countryCode: String,
            forceRefresh: Boolean,
            cacheTTL: Duration,
        ): ThemeDestination? = fail()
    }

    private val storeReview = object : StoreReviewRepository {
        override suspend fun fetchStoreReview(forceRefresh: Boolean, cacheTTL: Duration): RatingApiResponse = fail()
    }

    private val twins: List<Pair<String, suspend () -> RepositoryResult<*>>> = listOf(
        "getCountriesResult" to { countries.getCountriesResult() },
        "getPopularCountriesResult" to { countries.getPopularCountriesResult() },
        "getEsimsResult" to { esims.getEsimsResult() },
        "getActiveEsimsResult" to { esims.getActiveEsimsResult() },
        "getArchivedEsimsResult" to { esims.getArchivedEsimsResult() },
        "getEsimByIccidResult" to { esims.getEsimByIccidResult("8944") },
        "getTopUpPackagesResult" to { packages.getTopUpPackagesResult("8944") },
        "getPackagesPageResult" to { packages.getPackagesPageResult(Destination(code = "FR")) },
        "checkStockResult" to { packages.checkStockResult(1) },
        "getOrderHistoryResult" to { orders.getOrderHistoryResult() },
        "getOrderDetailsResult" to { orders.getOrderDetailsResult("order-1") },
        "getLoyaltyBalanceResult" to { loyalty.getLoyaltyBalanceResult() },
        "fetchDestinationFaqsResult" to { faqs.fetchDestinationFaqsResult("france") },
        "fetchPageThemeResult" to { themes.fetchPageThemeResult("home") },
        "fetchDestinationThemeResult" to { themes.fetchDestinationThemeResult("FR") },
        "fetchStoreReviewResult" to { storeReview.fetchStoreReviewResult() },
    )

    @Test
    fun `no default Result twin throws when its plain read fails`() = runBlocking {
        val problems = twins.mapNotNull { (name, call) ->
            val outcome = runCatching { call() }
            val result = outcome.getOrNull()
            when {
                result == null -> "$name threw ${outcome.exceptionOrNull()}"
                result.failure !is SdkError.NoInternetConnection -> "$name reported ${result.failure}"
                else -> null
            }
        }

        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a failed default twin gives the empty value its type allows`() = runBlocking {
        assertEquals(emptyList<Country>(), countries.getCountriesResult().value)
        assertNull(esims.getEsimByIccidResult("8944").value)
        assertEquals(PackagesPage(), packages.getPackagesPageResult(Destination(code = "FR")).value)
        assertNull(themes.fetchPageThemeResult("home").value)
    }

    @Test
    fun `a failure that is not an SdkError is wrapped`() = runBlocking {
        failure = IllegalStateException("boom")

        val result = countries.getCountriesResult()

        assertTrue(result.failure is SdkError.Unknown)
    }

    @Test
    fun `cancellation passes through a default twin`() = runBlocking {
        failure = CancellationException("cancelled")

        val thrown = runCatching { countries.getCountriesResult() }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
    }
}
