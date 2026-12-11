package io.esimplified.consumercheck

import android.app.Application
import io.esimplified.sdk.EsimplifiedSdk
import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.SdkEnvironment
import io.esimplified.sdk.auth.RefreshedTokens
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.koinModule
import io.esimplified.sdk.model.Destination
import io.esimplified.sdk.network.SdkError
import io.esimplified.sdk.repository.RepositoryResult

class ConsumerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EsimplifiedSdk.initialize(
            context = this,
            config = SdkConfig(
                environment = SdkEnvironment.STAGING,
                clientName = "consumer-check",
                clientId = "id",
                clientSecret = "secret",
            ),
            tokenRefresher = PartnerTokenRefresher(),
        )
        EsimplifiedSdk.koinModule()
    }
}

class PartnerTokenRefresher : TokenRefresher {
    override suspend fun refreshTokens(): RefreshedTokens =
        RefreshedTokens(accessToken = "access", refreshToken = "refresh", expiresInSeconds = 3600)
}

fun describe(error: SdkError): String = when (error) {
    is SdkError.ApiError -> "${error.statusCode} ${error.apiCode}"
    is SdkError.AuthenticationRequired -> "signed out"
    is SdkError.NoInternetConnection -> "offline"
    is SdkError.DecodingError -> "decoding"
    is SdkError.InvalidURL -> "url"
    is SdkError.Unknown -> "unknown"
}

fun <T> describe(result: RepositoryResult<T>): String =
    "${result.value} stale=${result.isStale} failed=${result.didFail} offline=${result.isOffline}"

suspend fun useEveryRepository() {
    describe(EsimplifiedSdk.countryRepository.getCountriesResult())
    EsimplifiedSdk.countryRepository.getCountries()
    EsimplifiedSdk.countryRepository.getPopularCountries()
    EsimplifiedSdk.countryRepository.search("fr")
    EsimplifiedSdk.packagesRepository.getPackagesPage(Destination(code = "FR"))
    describe(EsimplifiedSdk.packagesRepository.getPackagesPageResult(Destination(code = "FR")))
    EsimplifiedSdk.esimRepository.getEsims()
    describe(EsimplifiedSdk.esimRepository.getEsimsResult())
    EsimplifiedSdk.ordersRepository.getOrderHistory()
    EsimplifiedSdk.ordersRepository.getOrdersPage()
    EsimplifiedSdk.ordersRepository.getOrderInvoice("uuid")
    EsimplifiedSdk.ordersRepository.awaitSettlement("uuid")
    EsimplifiedSdk.userRepository.fetchProfile()
    EsimplifiedSdk.userRepository.updateProfile(firstName = "A")
    EsimplifiedSdk.userRepository.getUserLocation()
    EsimplifiedSdk.authRepository.login("a@b.c", "pw")
    EsimplifiedSdk.paymentsRepository.getPaymentMethods()
    EsimplifiedSdk.promoCodeRepository.getPromoCode()
    EsimplifiedSdk.loyaltyRepository.getLoyaltyBalance()
    EsimplifiedSdk.notificationRepository.getSettings()
    EsimplifiedSdk.visaRewardsRepository.getIframe(isEU = false)
    EsimplifiedSdk.phoneVerificationRepository.verifyCode("123456")
    EsimplifiedSdk.vouchersRepository.redeemVoucher("CODE")
    EsimplifiedSdk.themeRepository.fetchPageTheme("home")
    EsimplifiedSdk.faqAndSupportRepository.fetchFaqs(language = "en")
    EsimplifiedSdk.marketingRepository.fetchPromos(language = "en")
    EsimplifiedSdk.localizationRepository.fetchLocalization()
    EsimplifiedSdk.storeReviewRepository.fetchStoreReview()
    EsimplifiedSdk.clearAllCaches()
}
