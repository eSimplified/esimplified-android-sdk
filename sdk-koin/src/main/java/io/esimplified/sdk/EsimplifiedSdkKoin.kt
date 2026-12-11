package io.esimplified.sdk

import org.koin.core.module.Module
import org.koin.dsl.module

fun EsimplifiedSdk.koinModule(): Module = module {
    factory { authRepository }
    factory { userRepository }
    factory { countryRepository }
    factory { packagesRepository }
    factory { esimRepository }
    factory { ordersRepository }
    factory { paymentsRepository }
    factory { promoCodeRepository }
    factory { loyaltyRepository }
    factory { notificationRepository }
    factory { visaRewardsRepository }
    factory { phoneVerificationRepository }
    factory { vouchersRepository }
    factory { themeRepository }
    factory { faqAndSupportRepository }
    factory { marketingRepository }
    factory { localizationRepository }
    factory { storeReviewRepository }
}
