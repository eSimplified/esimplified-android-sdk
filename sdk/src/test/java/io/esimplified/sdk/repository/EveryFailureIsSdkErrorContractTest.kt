package io.esimplified.sdk.repository

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.model.CustomerDetails
import io.esimplified.sdk.model.Destination
import io.esimplified.sdk.model.GiftCardRedeemRequest
import io.esimplified.sdk.model.MokafaaOtpPurpose
import io.esimplified.sdk.model.NotificationSettings
import io.esimplified.sdk.model.PaymentRequest
import io.esimplified.sdk.model.PhoneOtpChannel
import io.esimplified.sdk.model.TransactionType
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.network.SdkError
import io.esimplified.sdk.repository.impl.AuthRepositoryImpl
import io.esimplified.sdk.repository.impl.CountryRepositoryImpl
import io.esimplified.sdk.repository.impl.EsimRepositoryImpl
import io.esimplified.sdk.repository.impl.FaqAndSupportRepositoryImpl
import io.esimplified.sdk.repository.impl.LocalizationRepositoryImpl
import io.esimplified.sdk.repository.impl.LoyaltyRepositoryImpl
import io.esimplified.sdk.repository.impl.MarketingRepositoryImpl
import io.esimplified.sdk.repository.impl.NotificationRepositoryImpl
import io.esimplified.sdk.repository.impl.OrdersRepositoryImpl
import io.esimplified.sdk.repository.impl.PackagesRepositoryImpl
import io.esimplified.sdk.repository.impl.PaymentsRepositoryImpl
import io.esimplified.sdk.repository.impl.PhoneVerificationRepositoryImpl
import io.esimplified.sdk.repository.impl.PromoCodeRepositoryImpl
import io.esimplified.sdk.repository.impl.StoreReviewRepositoryImpl
import io.esimplified.sdk.repository.impl.ThemeRepositoryImpl
import io.esimplified.sdk.repository.impl.UserRepositoryImpl
import io.esimplified.sdk.repository.impl.VisaRewardsRepositoryImpl
import io.esimplified.sdk.repository.impl.VouchersRepositoryImpl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create
import java.time.LocalDateTime
import kotlin.coroutines.Continuation
import kotlin.time.Duration.Companion.milliseconds

class EveryFailureIsSdkErrorContractTest {

    private class Repositories(apiService: ApiService) {
        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        private val cache = SdkCache()
        private val storage = FakeSecureStorage()
        val session = DefaultSessionManager(storage).apply {
            save(
                Auth.Authenticated(
                    user = Customer(id = "user-1", email = "a@b.c"),
                    expires = LocalDateTime.now().plusHours(1),
                    accessToken = "access",
                    refreshToken = "refresh",
                )
            )
        }
        val auth: AuthRepository = AuthRepositoryImpl(apiService, session, storage, cache)
        val user: UserRepository = UserRepositoryImpl(apiService, session)
        val country: CountryRepository = CountryRepositoryImpl(apiService, cache)
        val packages: PackagesRepository = PackagesRepositoryImpl(apiService, cache)
        val esim: EsimRepository = EsimRepositoryImpl(apiService, cache)
        val orders: OrdersRepository = OrdersRepositoryImpl(apiService, cache)
        val payments: PaymentsRepository = PaymentsRepositoryImpl(apiService, session)
        val promoCode: PromoCodeRepository = PromoCodeRepositoryImpl(apiService, json)
        val loyalty: LoyaltyRepository = LoyaltyRepositoryImpl(apiService, cache)
        val notification: NotificationRepository = NotificationRepositoryImpl(apiService)
        val visaRewards: VisaRewardsRepository = VisaRewardsRepositoryImpl(apiService)
        val phoneVerification: PhoneVerificationRepository = PhoneVerificationRepositoryImpl(apiService)
        val vouchers: VouchersRepository = VouchersRepositoryImpl(apiService)
        val theme: ThemeRepository = ThemeRepositoryImpl(apiService, cache)
        val faq: FaqAndSupportRepository = FaqAndSupportRepositoryImpl(apiService, cache)
        val marketing: MarketingRepository = MarketingRepositoryImpl(apiService, cache)
        val localization: LocalizationRepository = LocalizationRepositoryImpl(apiService, cache)
        val storeReview: StoreReviewRepository = StoreReviewRepositoryImpl(apiService, cache)
    }

    private enum class Kind { THROWS, RESULT, NEVER_FAILS }

    private class Call(
        val owner: Class<*>,
        val method: String,
        val kind: Kind = Kind.THROWS,
        val decodesBody: Boolean = true,
        val run: suspend Repositories.() -> Any?,
    ) {
        val label: String get() = "${owner.simpleName}.$method"
    }

    private val paymentRequest = PaymentRequest(
        type = PaymentRequest.Type.BUY,
        customer = CustomerDetails(email = "a@b.c"),
        packageTypeId = 1,
        paymentMethod = PaymentRequest.Method.STRIPE_INTENT,
    )
    private val transactionType = TransactionType.entries.first()
    private val destination = Destination(code = "FR")

    private fun throwing(owner: Class<*>, method: String, decodesBody: Boolean = true, run: suspend Repositories.() -> Any?) =
        Call(owner, method, Kind.THROWS, decodesBody, run)

    private fun result(owner: Class<*>, method: String, run: suspend Repositories.() -> RepositoryResult<*>) =
        Call(owner, method, Kind.RESULT, true, run)

    private val calls: List<Call> = listOf(
        throwing(AuthRepository::class.java, "login") { auth.login("a@b.c", "password") },
        throwing(AuthRepository::class.java, "loginWithRefreshToken") { auth.loginWithRefreshToken("refresh") },
        throwing(AuthRepository::class.java, "signInWithGoogle") {
            auth.signInWithGoogle("a@b.c", "A", "B", "A B", "+100", "account", "id-token")
        },
        throwing(AuthRepository::class.java, "register") { auth.register("a@b.c", "password", "A", "B", "+100", null) },
        throwing(AuthRepository::class.java, "forgotPassword") { auth.forgotPassword("a@b.c") },
        throwing(AuthRepository::class.java, "changePassword") { auth.changePassword("old", "new") },
        throwing(AuthRepository::class.java, "resetPassword") { auth.resetPassword("a@b.c", "token", "new") },
        throwing(AuthRepository::class.java, "verifyEmail") { auth.verifyEmail("a@b.c", code = "123456") },
        throwing(AuthRepository::class.java, "deleteProfile") { auth.deleteProfile() },
        Call(AuthRepository::class.java, "logout", Kind.NEVER_FAILS) { auth.logout() },

        throwing(UserRepository::class.java, "fetchProfile") { user.fetchProfile() },
        throwing(UserRepository::class.java, "updateProfile") { user.updateProfile(firstName = "A") },
        throwing(UserRepository::class.java, "updatePreferences") { user.updatePreferences("en", "USD") },
        throwing(UserRepository::class.java, "getUserLocation") { user.getUserLocation() },

        throwing(CountryRepository::class.java, "getCountries") { country.getCountries() },
        throwing(CountryRepository::class.java, "getPopularCountries") { country.getPopularCountries() },
        throwing(CountryRepository::class.java, "search") { country.search("fr") },
        result(CountryRepository::class.java, "getCountriesResult") { country.getCountriesResult() },
        result(CountryRepository::class.java, "getPopularCountriesResult") { country.getPopularCountriesResult() },

        throwing(EsimRepository::class.java, "getEsims") { esim.getEsims() },
        throwing(EsimRepository::class.java, "getActiveEsims") { esim.getActiveEsims() },
        throwing(EsimRepository::class.java, "getArchivedEsims") { esim.getArchivedEsims() },
        throwing(EsimRepository::class.java, "getEsimByIccid") { esim.getEsimByIccid("8944") },
        result(EsimRepository::class.java, "getEsimsResult") { esim.getEsimsResult() },
        result(EsimRepository::class.java, "getActiveEsimsResult") { esim.getActiveEsimsResult() },
        result(EsimRepository::class.java, "getArchivedEsimsResult") { esim.getArchivedEsimsResult() },
        result(EsimRepository::class.java, "getEsimByIccidResult") { esim.getEsimByIccidResult("8944") },
        throwing(EsimRepository::class.java, "updateEsim", decodesBody = false) { esim.updateEsim("8944", name = "Trip") },

        throwing(PackagesRepository::class.java, "getTopUpPackages") { packages.getTopUpPackages("8944") },
        throwing(PackagesRepository::class.java, "getPackagesPage") { packages.getPackagesPage(destination) },
        throwing(PackagesRepository::class.java, "checkStock") { packages.checkStock(1) },
        result(PackagesRepository::class.java, "getTopUpPackagesResult") { packages.getTopUpPackagesResult("8944") },
        result(PackagesRepository::class.java, "getPackagesPageResult") { packages.getPackagesPageResult(destination) },
        result(PackagesRepository::class.java, "checkStockResult") { packages.checkStockResult(1) },

        throwing(OrdersRepository::class.java, "getOrderHistory") { orders.getOrderHistory() },
        throwing(OrdersRepository::class.java, "getOrderDetails") { orders.getOrderDetails("order-1") },
        throwing(OrdersRepository::class.java, "getOrdersPage") { orders.getOrdersPage() },
        result(OrdersRepository::class.java, "getOrderHistoryResult") { orders.getOrderHistoryResult() },
        result(OrdersRepository::class.java, "getOrderDetailsResult") { orders.getOrderDetailsResult("order-1") },
        result(OrdersRepository::class.java, "getOrdersPageResult") { orders.getOrdersPageResult() },
        throwing(OrdersRepository::class.java, "getOrderInvoice", decodesBody = false) { orders.getOrderInvoice("order-1") },
        Call(OrdersRepository::class.java, "awaitSettlement", Kind.NEVER_FAILS) {
            orders.awaitSettlement("order-1", interval = 10.milliseconds, timeout = 60.milliseconds)
        },
        throwing(OrdersRepository::class.java, "trackOrder", decodesBody = false) { orders.trackOrder("order-1") },

        throwing(PaymentsRepository::class.java, "getPaymentIntent") { payments.getPaymentIntent(paymentRequest) },
        throwing(PaymentsRepository::class.java, "getPaymentMethods") { payments.getPaymentMethods() },
        throwing(PaymentsRepository::class.java, "deletePaymentMethod") { payments.deletePaymentMethod("pm_1") },
        throwing(PaymentsRepository::class.java, "createPaymentMethodSetupIntent") {
            payments.createPaymentMethodSetupIntent()
        },
        throwing(PaymentsRepository::class.java, "verifyPaymentMethod") { payments.verifyPaymentMethod("pm_1", "CODE") },
        throwing(PaymentsRepository::class.java, "payWithStoredPaymentMethod") {
            payments.payWithStoredPaymentMethod("pm_1", transactionType, 1)
        },
        throwing(PaymentsRepository::class.java, "startSmartPayPayment") {
            payments.startSmartPayPayment(transactionType, 1, redirectUrl = "app://return")
        },

        throwing(PromoCodeRepository::class.java, "addPromoCode") { promoCode.addPromoCode("CODE") },
        throwing(PromoCodeRepository::class.java, "getPromoCode") { promoCode.getPromoCode() },
        throwing(PromoCodeRepository::class.java, "removePromoCode") { promoCode.removePromoCode() },

        throwing(LoyaltyRepository::class.java, "getLoyaltyBalance") { loyalty.getLoyaltyBalance() },
        result(LoyaltyRepository::class.java, "getLoyaltyBalanceResult") { loyalty.getLoyaltyBalanceResult() },
        throwing(LoyaltyRepository::class.java, "getKredsQuote") { loyalty.getKredsQuote(1, 10.0) },
        throwing(LoyaltyRepository::class.java, "getMokafaaQuote") { loyalty.getMokafaaQuote(1, 10) },
        throwing(LoyaltyRepository::class.java, "initiateMokafaaOtp") {
            loyalty.initiateMokafaaOtp(MokafaaOtpPurpose.CHECKOUT)
        },
        throwing(LoyaltyRepository::class.java, "validateMokafaaOtp") { loyalty.validateMokafaaOtp("session", "1234") },

        throwing(NotificationRepository::class.java, "getSettings") { notification.getSettings() },
        throwing(NotificationRepository::class.java, "updateSettings", decodesBody = false) {
            notification.updateSettings(listOf(NotificationSettings("marketing", true)))
        },

        throwing(VisaRewardsRepository::class.java, "getIframe") { visaRewards.getIframe(isEU = false) },
        throwing(VisaRewardsRepository::class.java, "verify") { visaRewards.verify("token") },
        throwing(VisaRewardsRepository::class.java, "activate") { visaRewards.activate("token", "reward") },

        throwing(PhoneVerificationRepository::class.java, "sendCode") {
            phoneVerification.sendCode("+100", PhoneOtpChannel.entries.first())
        },
        throwing(PhoneVerificationRepository::class.java, "verifyCode") { phoneVerification.verifyCode("123456") },

        throwing(VouchersRepository::class.java, "redeemVoucher") { vouchers.redeemVoucher("CODE") },
        throwing(VouchersRepository::class.java, "previewGiftCard") { vouchers.previewGiftCard("1234") },
        throwing(VouchersRepository::class.java, "redeemGiftCard") {
            vouchers.redeemGiftCard(GiftCardRedeemRequest(pin = "1234"))
        },

        throwing(ThemeRepository::class.java, "fetchPageTheme") { theme.fetchPageTheme("home") },
        throwing(ThemeRepository::class.java, "fetchDestinationTheme") { theme.fetchDestinationTheme("FR") },
        result(ThemeRepository::class.java, "fetchPageThemeResult") { theme.fetchPageThemeResult("home") },
        result(ThemeRepository::class.java, "fetchDestinationThemeResult") { theme.fetchDestinationThemeResult("FR") },

        throwing(FaqAndSupportRepository::class.java, "fetchDestinationFaqs") { faq.fetchDestinationFaqs("france") },
        throwing(FaqAndSupportRepository::class.java, "fetchTerms") { faq.fetchTerms("en") },
        throwing(FaqAndSupportRepository::class.java, "fetchPrivacy") { faq.fetchPrivacy("en") },
        throwing(FaqAndSupportRepository::class.java, "fetchFaqs") { faq.fetchFaqs("en") },
        result(FaqAndSupportRepository::class.java, "fetchDestinationFaqsResult") {
            faq.fetchDestinationFaqsResult("france")
        },
        result(FaqAndSupportRepository::class.java, "fetchTermsResult") { faq.fetchTermsResult("en") },
        result(FaqAndSupportRepository::class.java, "fetchPrivacyResult") { faq.fetchPrivacyResult("en") },
        result(FaqAndSupportRepository::class.java, "fetchFaqsResult") { faq.fetchFaqsResult("en") },

        throwing(MarketingRepository::class.java, "fetchPromos") { marketing.fetchPromos("en") },
        result(MarketingRepository::class.java, "fetchPromosResult") { marketing.fetchPromosResult("en") },

        throwing(LocalizationRepository::class.java, "fetchLocalization") { localization.fetchLocalization() },
        result(LocalizationRepository::class.java, "fetchLocalizationResult") { localization.fetchLocalizationResult() },

        throwing(StoreReviewRepository::class.java, "fetchStoreReview") { storeReview.fetchStoreReview() },
        result(StoreReviewRepository::class.java, "fetchStoreReviewResult") { storeReview.fetchStoreReviewResult() },
    )

    private val servers = mutableListOf<MockWebServer>()

    @After
    fun teardown() {
        servers.forEach { runCatching { it.shutdown() } }
    }

    @Test
    fun `the table lists every public suspend method of every repository`() {
        val missing = calls.map { it.owner }.distinct().flatMap { owner ->
            val listed = calls.filter { it.owner == owner }.map { it.method }.toSet()
            suspendMethodNames(owner).filterNot { it in listed }.map { "${owner.simpleName}.$it" }
        }

        assertEquals(18, calls.map { it.owner }.distinct().size)
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `offline every method fails with NoInternetConnection`() {
        val unreachable = MockWebServer().apply { start() }
        val baseUrl = unreachable.url("/").toString()
        unreachable.shutdown()

        val violations = violations(baseUrl) { it is SdkError.NoInternetConnection }

        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `on HTTP 500 every method fails with ApiError 500`() {
        val baseUrl = serve(MockResponse().setResponseCode(500).setBody("""{"detail":"failed"}"""))

        val violations = violations(baseUrl) { it is SdkError.ApiError && it.statusCode == 500 }

        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `on HTTP 500 with an empty body every method fails with ApiError 500`() {
        val baseUrl = serve(MockResponse().setResponseCode(500))

        val violations = violations(baseUrl) { it is SdkError.ApiError && it.statusCode == 500 }

        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `on a gateway's html page every method fails with ApiError 502 and does not repeat the page`() {
        val baseUrl = serve(
            MockResponse()
                .setResponseCode(502)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><head><title>502 Bad Gateway</title></head><body>gateway-node-7</body></html>")
        )

        val violations = violations(baseUrl) {
            it is SdkError.ApiError && it.statusCode == 502 && !it.message.orEmpty().contains("gateway-node-7")
        }

        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `on malformed JSON every decoding method fails with DecodingError`() {
        val baseUrl = serve(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("not json")
        )

        val violations = violations(baseUrl, onlyDecoding = true) { it is SdkError.DecodingError }

        assertEquals(emptyList<String>(), violations)
    }

    private fun violations(
        baseUrl: String,
        onlyDecoding: Boolean = false,
        expected: (SdkError) -> Boolean,
    ): List<String> = calls.mapNotNull { call ->
        val repositories = Repositories(apiService(baseUrl))
        val outcome = runBlocking { runCatching { call.run(repositories) } }
        val thrown = outcome.exceptionOrNull()
        val mustMatch = !onlyDecoding || call.decodesBody
        when (call.kind) {
            Kind.NEVER_FAILS -> thrown?.let { "${call.label} threw $it" }
            Kind.RESULT -> {
                val failure = (outcome.getOrNull() as? RepositoryResult<*>)?.failure
                when {
                    thrown != null -> "${call.label} threw $thrown"
                    failure == null || !expected(failure) -> "${call.label} reported $failure"
                    else -> null
                }
            }
            Kind.THROWS -> when {
                thrown == null && mustMatch -> "${call.label} did not fail"
                thrown == null -> null
                thrown !is SdkError -> "${call.label} threw a non-SdkError: $thrown"
                mustMatch && !expected(thrown) -> "${call.label} threw $thrown"
                else -> null
            }
        }
    }

    private fun serve(response: MockResponse): String {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = response.clone()
        }
        server.start()
        servers.add(server)
        return server.url("/").toString()
    }

    private fun apiService(baseUrl: String): ApiService {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()
    }

    private fun suspendMethodNames(owner: Class<*>): Set<String> {
        assertTrue(owner.isInterface)
        return owner.declaredMethods
            .filter { method -> method.parameterTypes.lastOrNull() == Continuation::class.java }
            .map { it.name }
            .filterNot { it.contains('$') }
            .map { it.substringBefore('-') }
            .filterNot { it == "invalidateCache" }
            .toSet()
    }
}
