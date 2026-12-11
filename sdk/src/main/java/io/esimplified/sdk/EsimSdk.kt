package io.esimplified.sdk

import android.content.Context
import android.content.pm.ApplicationInfo
import io.esimplified.sdk.auth.DefaultSecureStorage
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.auth.SecureStorageProvider
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.auth.cacheOwner
import io.esimplified.sdk.di.SdkGraph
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

object EsimplifiedSdk {
    const val VERSION: String = "5.0.0"

    private const val NOT_INITIALIZED = "EsimplifiedSdk not initialized. Call EsimplifiedSdk.initialize() first."

    private var _config: SdkConfig? = null
    private var _sessionManager: SessionManager? = null
    private var _storageProvider: SecureStorageProvider? = null
    private var _context: Context? = null
    private var _cache: SdkCache? = null
    private var _tokenRefresher: TokenRefresher? = null
    @Volatile private var _graph: SdkGraph? = null

    internal val config: SdkConfig
        get() = _config ?: error(NOT_INITIALIZED)

    val sessionManager: SessionManager
        get() = _sessionManager ?: error(NOT_INITIALIZED)

    internal val storageProvider: SecureStorageProvider
        get() = _storageProvider ?: error(NOT_INITIALIZED)

    internal val context: Context
        get() = _context ?: error(NOT_INITIALIZED)

    internal val cache: SdkCache
        get() = _cache ?: error(NOT_INITIALIZED)

    private val graph: SdkGraph
        get() = _graph ?: synchronized(this) {
            _graph ?: SdkGraph(context, config, sessionManager, storageProvider, cache, _tokenRefresher).also { _graph = it }
        }

    val authRepository: AuthRepository get() = graph.authRepository
    val userRepository: UserRepository get() = graph.userRepository
    val countryRepository: CountryRepository get() = graph.countryRepository
    val packagesRepository: PackagesRepository get() = graph.packagesRepository
    val esimRepository: EsimRepository get() = graph.esimRepository
    val ordersRepository: OrdersRepository get() = graph.ordersRepository
    val paymentsRepository: PaymentsRepository get() = graph.paymentsRepository
    val promoCodeRepository: PromoCodeRepository get() = graph.promoCodeRepository
    val loyaltyRepository: LoyaltyRepository get() = graph.loyaltyRepository
    val notificationRepository: NotificationRepository get() = graph.notificationRepository
    val visaRewardsRepository: VisaRewardsRepository get() = graph.visaRewardsRepository
    val phoneVerificationRepository: PhoneVerificationRepository get() = graph.phoneVerificationRepository
    val vouchersRepository: VouchersRepository get() = graph.vouchersRepository
    val themeRepository: ThemeRepository get() = graph.themeRepository
    val faqAndSupportRepository: FaqAndSupportRepository get() = graph.faqAndSupportRepository
    val marketingRepository: MarketingRepository get() = graph.marketingRepository
    val localizationRepository: LocalizationRepository get() = graph.localizationRepository
    val storeReviewRepository: StoreReviewRepository get() = graph.storeReviewRepository

    fun initialize(
        context: Context,
        config: SdkConfig,
        storageProvider: SecureStorageProvider? = null,
        sessionManager: SessionManager? = null,
        tokenRefresher: TokenRefresher? = null,
    ) {
        synchronized(this) {
            _context = context.applicationContext
            _config = config
            _storageProvider = storageProvider ?: DefaultSecureStorage(context.applicationContext)
            _sessionManager = sessionManager ?: DefaultSessionManager(_storageProvider!!)
            _tokenRefresher = tokenRefresher
            SdkLog.delegate = config.logger
            SdkLog.isEnabled = config.enableLogging || context.applicationContext.isDebuggable()
            val activeSessionManager = _sessionManager!!
            _cache = SdkCache(isEnabled = config.enableCaching, owner = { activeSessionManager.cacheOwner() })
            _graph = null
        }
    }

    fun clearAllCaches() {
        val cache = _cache
        if (cache == null) {
            SdkLog.d("clearAllCaches called before initialize; nothing to clear")
            return
        }
        cache.clear()
        SdkLog.d("Cleared all SDK caches")
    }

    private fun Context.isDebuggable(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
