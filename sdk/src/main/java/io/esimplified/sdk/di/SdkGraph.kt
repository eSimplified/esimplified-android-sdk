package io.esimplified.sdk.di

import android.content.Context
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.auth.SecureStorageProvider
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.RedactingHttpLogger
import io.esimplified.sdk.network.SdkAuthInterceptor
import io.esimplified.sdk.network.SdkCache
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
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.create
import java.io.File
import java.util.concurrent.TimeUnit

internal class SdkGraph(
    context: Context,
    config: SdkConfig,
    sessionManager: SessionManager,
    storageProvider: SecureStorageProvider,
    cache: SdkCache,
    tokenRefresher: TokenRefresher?,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    init {
        runCatching { File(context.cacheDir, RETIRED_HTTP_CACHE_FOLDER).deleteRecursively() }
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(SdkAuthInterceptor(sessionManager = sessionManager, config = config, tokenRefresher = tokenRefresher))
        .apply { if (config.enableLogging) addInterceptor(RedactingHttpLogger()) }
        .build()

    private val apiService: ApiService = Retrofit.Builder()
        .baseUrl(config.baseUrl + "/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create()

    val authRepository: AuthRepository = AuthRepositoryImpl(apiService, sessionManager, storageProvider, cache)
    val countryRepository: CountryRepository = CountryRepositoryImpl(apiService, cache)
    val packagesRepository: PackagesRepository = PackagesRepositoryImpl(apiService, cache)
    val esimRepository: EsimRepository = EsimRepositoryImpl(apiService, cache)
    val ordersRepository: OrdersRepository = OrdersRepositoryImpl(apiService, cache)
    val paymentsRepository: PaymentsRepository = PaymentsRepositoryImpl(apiService, sessionManager)
    val promoCodeRepository: PromoCodeRepository = PromoCodeRepositoryImpl(apiService, json)
    val loyaltyRepository: LoyaltyRepository = LoyaltyRepositoryImpl(apiService, cache)
    val userRepository: UserRepository = UserRepositoryImpl(apiService, sessionManager)
    val notificationRepository: NotificationRepository = NotificationRepositoryImpl(apiService)
    val visaRewardsRepository: VisaRewardsRepository = VisaRewardsRepositoryImpl(apiService)
    val phoneVerificationRepository: PhoneVerificationRepository = PhoneVerificationRepositoryImpl(apiService)
    val vouchersRepository: VouchersRepository = VouchersRepositoryImpl(apiService)
    val themeRepository: ThemeRepository = ThemeRepositoryImpl(apiService, cache)
    val faqAndSupportRepository: FaqAndSupportRepository = FaqAndSupportRepositoryImpl(apiService, cache)
    val marketingRepository: MarketingRepository = MarketingRepositoryImpl(apiService, cache)
    val localizationRepository: LocalizationRepository = LocalizationRepositoryImpl(apiService, cache)
    val storeReviewRepository: StoreReviewRepository = StoreReviewRepositoryImpl(apiService, cache)

    private companion object {
        const val RETIRED_HTTP_CACHE_FOLDER = "esimplified_http_cache"
    }
}
