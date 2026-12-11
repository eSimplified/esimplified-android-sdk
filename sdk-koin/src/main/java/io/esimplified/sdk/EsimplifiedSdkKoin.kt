package io.esimplified.sdk

import org.koin.core.module.Module
import org.koin.dsl.module

fun EsimplifiedSdk.koinModule(): Module = module {
    single { authRepository }
    single { userRepository }
    single { countryRepository }
    single { packagesRepository }
    single { esimRepository }
    single { ordersRepository }
    single { paymentsRepository }
    single { promoCodeRepository }
    single { loyaltyRepository }
    single { notificationRepository }
    single { visaRewardsRepository }
    single { phoneVerificationRepository }
    single { vouchersRepository }
    single { themeRepository }
    single { faqAndSupportRepository }
    single { marketingRepository }
    single { localizationRepository }
    single { storeReviewRepository }
}
