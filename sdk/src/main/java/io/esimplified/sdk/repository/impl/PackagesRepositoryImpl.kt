package io.esimplified.sdk.repository.impl

import io.esimplified.sdk.repository.PackagesRepository

import io.esimplified.sdk.model.CheckStockResponse
import io.esimplified.sdk.model.Destination
import io.esimplified.sdk.model.PackagePlan
import io.esimplified.sdk.model.PackagesPage
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.repository.RepositoryResult
import io.esimplified.sdk.repository.cachedListResult
import io.esimplified.sdk.repository.cachedResult
import io.esimplified.sdk.repository.listOrThrow
import io.esimplified.sdk.repository.orNullIfBlank
import io.esimplified.sdk.repository.valueOrThrow
import kotlin.time.Duration

internal class PackagesRepositoryImpl(
    private val apiService: ApiService,
    private val cache: SdkCache,
) : PackagesRepository {

    // region Packages
    override suspend fun getPackagesPage(
        destination: Destination,
        forceRefresh: Boolean,
        cacheTTL: Duration,
        promoCode: String?,
    ): PackagesPage = pageResult(destination, forceRefresh, cacheTTL, promoCode).valueOrThrow()

    override suspend fun getPackagesPageResult(
        destination: Destination,
        forceRefresh: Boolean,
        cacheTTL: Duration,
        promoCode: String?,
    ): RepositoryResult<PackagesPage> {
        val result = pageResult(destination, forceRefresh, cacheTTL, promoCode)
        return RepositoryResult(
            value = result.value ?: PackagesPage(),
            isStale = result.isStale,
            failure = result.failure,
        )
    }

    private suspend fun pageResult(
        destination: Destination,
        forceRefresh: Boolean,
        cacheTTL: Duration,
        promoCode: String?,
    ): RepositoryResult<PackagesPage?> {
        val appliedPromoCode = promoCode.orNullIfBlank()
        return cache.cachedResult<PackagesPage>(
            packagesPageKey(destination, appliedPromoCode),
            forceRefresh,
            cacheTTL,
        ) {
            val response = apiService.getPackageListBy(
                code = destination.code,
                name = destination.name,
                slug = destination.slug,
                promoCode = appliedPromoCode,
            )
            PackagesPage(
                packages = response.results,
                totalCount = response.count,
                promoCode = response.promoCode,
            )
        }
    }

    override suspend fun getTopUpPackages(
        iccid: String,
        forceRefresh: Boolean,
        cacheTTL: Duration,
    ): List<PackagePlan> = getTopUpPackagesResult(iccid, forceRefresh, cacheTTL).listOrThrow()

    override suspend fun getTopUpPackagesResult(
        iccid: String,
        forceRefresh: Boolean,
        cacheTTL: Duration,
    ): RepositoryResult<List<PackagePlan>> =
        cache.cachedListResult(topUpPackagesKey(iccid), forceRefresh, cacheTTL) {
            apiService.getEsimTopUpPackages(iccid = iccid).results
        }
    // endregion

    // region Stock
    override suspend fun checkStock(
        packageTypeId: Int,
        forceRefresh: Boolean,
        cacheTTL: Duration,
    ): CheckStockResponse = checkStockResult(packageTypeId, forceRefresh, cacheTTL).valueOrThrow()

    override suspend fun checkStockResult(
        packageTypeId: Int,
        forceRefresh: Boolean,
        cacheTTL: Duration,
    ): RepositoryResult<CheckStockResponse?> =
        cache.cachedResult<CheckStockResponse>(checkStockKey(packageTypeId), forceRefresh, cacheTTL) {
            apiService.getPackageStock(packageTypeId = packageTypeId)
        }
    // endregion

    // region Cache
    override suspend fun invalidateCache() {
        cache.removeWithPrefix(PACKAGES_KEY_PREFIX)
        cache.removeWithPrefix(CHECK_STOCK_KEY_PREFIX)
    }

    private fun packagesPageKey(destination: Destination, promoCode: String?): String =
        "${PACKAGES_KEY_PREFIX}page_${destination.code}_${destination.name}_${destination.slug}" +
            promoKeySuffix(promoCode)

    private fun promoKeySuffix(promoCode: String?): String =
        promoCode?.let { "|promo=$it" }.orEmpty()

    private fun topUpPackagesKey(iccid: String): String = "${PACKAGES_KEY_PREFIX}topup_$iccid"

    private fun checkStockKey(packageTypeId: Int): String = "$CHECK_STOCK_KEY_PREFIX$packageTypeId"
    // endregion

    private companion object {
        const val PACKAGES_KEY_PREFIX = "packages_"
        const val CHECK_STOCK_KEY_PREFIX = "check_stock_"
    }
}
