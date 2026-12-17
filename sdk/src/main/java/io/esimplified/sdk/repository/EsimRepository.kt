package io.esimplified.sdk.repository

import io.esimplified.sdk.model.AssignedEsim
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface EsimRepository {

    // region Reads
    suspend fun getEsims(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): List<AssignedEsim>

    suspend fun getActiveEsims(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): List<AssignedEsim>

    suspend fun getArchivedEsims(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): List<AssignedEsim>

    suspend fun getEsimByIccid(
        iccid: String,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_DETAILS_TTL,
        includeBase64QrCode: Boolean = false,
    ): AssignedEsim
    // endregion

    // region Result reads
    suspend fun getEsimsResult(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): RepositoryResult<List<AssignedEsim>> =
        listResultOf { getEsims(showLegacy, isPrimary, forceRefresh, cacheTTL, includeBase64QrCode) }

    suspend fun getActiveEsimsResult(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): RepositoryResult<List<AssignedEsim>> =
        listResultOf { getActiveEsims(showLegacy, isPrimary, forceRefresh, cacheTTL, includeBase64QrCode) }

    suspend fun getArchivedEsimsResult(
        showLegacy: Boolean? = null,
        isPrimary: Boolean? = null,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_LIST_TTL,
        includeBase64QrCode: Boolean = false,
    ): RepositoryResult<List<AssignedEsim>> =
        listResultOf { getArchivedEsims(showLegacy, isPrimary, forceRefresh, cacheTTL, includeBase64QrCode) }

    suspend fun getEsimByIccidResult(
        iccid: String,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ESIM_DETAILS_TTL,
        includeBase64QrCode: Boolean = false,
    ): RepositoryResult<AssignedEsim?> =
        nullableResultOf { getEsimByIccid(iccid, forceRefresh, cacheTTL, includeBase64QrCode) }
    // endregion

    // region Writes
    suspend fun updateEsim(
        iccid: String,
        name: String? = null,
        isAutoTopUp: Boolean? = null,
        isArchived: Boolean? = null,
        isPrimary: Boolean? = null,
    )

    // endregion

    // region Cache
    suspend fun invalidateCache() = Unit
    // endregion

    companion object {
        val ESIM_LIST_TTL: Duration = 86400.seconds
        val ESIM_DETAILS_TTL: Duration = 300.seconds
    }
}
