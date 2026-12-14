package io.esimplified.sdk.repository.impl

import kotlinx.coroutines.CancellationException
import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.network.SdkError
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.model.CustomerDetails
import io.esimplified.sdk.model.ProfileResponse
import io.esimplified.sdk.model.UpdateCustomerPreferencesRequest
import io.esimplified.sdk.model.UserLocationResponse
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.repository.UserRepository
import io.esimplified.sdk.repository.apiRead
import io.esimplified.sdk.repository.apiRejection
import io.esimplified.sdk.repository.asApiError
import io.esimplified.sdk.repository.orNullIfBlank
import retrofit2.HttpException

internal class UserRepositoryImpl(
    private val apiService: ApiService,
    private val sessionManager: SessionManager,
) : UserRepository {

    private companion object {
        const val UPDATE_FAILED_MESSAGE = "Update failed"
    }

    // region Profile
    override suspend fun fetchProfile(): Customer = apiRead {
        val customerId = sessionCustomerId() ?: throw SdkError.AuthenticationRequired()
        val user = mergedWithSessionUser(withLoyaltyProvider(apiService.getUser()), customerId)
        saveUserOnCurrentSession(user, customerId)
        user
    }

    private fun sessionCustomerId(): String? =
        (sessionManager.getAuthState() as? Auth.Authenticated)?.user?.id

    private fun mergedWithSessionUser(user: Customer, customerId: String): Customer {
        val currentAuth = sessionManager.getAuthState()
        if (currentAuth !is Auth.Authenticated || currentAuth.user.id != customerId) {
            return user
        }
        return user.copy(
            referralCode = user.referralCode ?: currentAuth.user.referralCode
        )
    }

    private suspend fun refreshedProfileOrNull(): Customer? {
        return try {
            fetchProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SdkLog.e("Failed to re-fetch the customer profile after a partial update", e)
            null
        }
    }

    private fun saveUserOnCurrentSession(user: Customer, customerId: String?) {
        val currentAuth = sessionManager.getAuthState()
        if (currentAuth is Auth.Authenticated && currentAuth.user.id == customerId && currentAuth.user != user) {
            sessionManager.save(currentAuth.copy(user = user))
        }
    }

    private suspend fun withLoyaltyProvider(user: Customer): Customer {
        return try {
            val preferences = apiService.getCustomerPreferences()
            user.copy(
                loyaltyProvider = preferences.loyaltyProvider ?: user.loyaltyProvider,
                mokafaaEnrollment = preferences.mokafaaEnrollment ?: user.mokafaaEnrollment,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SdkLog.e("Failed to fetch customer preferences for loyalty provider", e)
            user
        }
    }

    override suspend fun updatePreferences(
        preferredLanguage: String?,
        preferredCurrency: String?
    ): Customer = apiRead {
        val customerId = sessionCustomerId()
        val response = apiService.updatePreferences(
            UpdateCustomerPreferencesRequest(
                preferredLanguage = preferredLanguage,
                preferredCurrency = preferredCurrency
            )
        )

        val refreshed = refreshedProfileOrNull()
        if (refreshed != null) {
            val reconciled = refreshed.copy(
                preferredLanguage = preferredLanguage ?: refreshed.preferredLanguage,
                preferredCurrency = preferredCurrency ?: refreshed.preferredCurrency
            )
            saveUserOnCurrentSession(reconciled, customerId)
            return@apiRead reconciled
        }

        val snapshot = sessionManager.getAuthState()
        if (snapshot is Auth.Authenticated && snapshot.user.id == customerId) {
            sessionManager.save(
                snapshot.copy(
                    user = snapshot.user.copy(
                        preferredLanguage = preferredLanguage,
                        preferredCurrency = preferredCurrency
                    )
                )
            )
        }

        response
    }

    override suspend fun updateProfile(
        firstName: String?,
        lastName: String?,
        phoneNumber: String?,
        email: String?,
        password: String?,
    ): ProfileResponse = apiRead {
        try {
            val customerId = sessionCustomerId()
            val userEmail = (sessionManager.getAuthState() as? Auth.Authenticated)?.user?.email.orEmpty()
            val fullName = listOfNotNull(firstName, lastName)
                .joinToString(" ")
                .takeIf { it.isNotEmpty() }

            val response = apiService.update(
                CustomerDetails(
                    firstName = firstName,
                    lastName = lastName,
                    phoneNumber = phoneNumber.orNullIfBlank(),
                    newEmail = email?.takeIf { it != userEmail },
                    password = password.orNullIfBlank(),
                )
            )

            if (response.detail != null) {
                throw apiRejection(response.detail, UPDATE_FAILED_MESSAGE)
            }

            if (response.success == false || response.updated == false) {
                throw apiRejection(response.detail ?: response.message, UPDATE_FAILED_MESSAGE)
            }

            val refreshed = refreshedProfileOrNull()
            if (refreshed != null) {
                saveUserOnCurrentSession(
                    refreshed.copy(
                        email = email ?: refreshed.email,
                        firstName = firstName ?: refreshed.firstName,
                        lastName = lastName ?: refreshed.lastName,
                        fullName = fullName ?: refreshed.fullName,
                        phoneNumber = phoneNumber.orNullIfBlank() ?: refreshed.phoneNumber,
                    ),
                    customerId,
                )
                return@apiRead response
            }

            val snapshot = sessionManager.getAuthState()
            if (snapshot is Auth.Authenticated && snapshot.user.id == customerId) {
                sessionManager.save(
                    snapshot.copy(
                        user = snapshot.user.copy(
                            email = email ?: snapshot.user.email,
                            firstName = firstName ?: snapshot.user.firstName,
                            lastName = lastName ?: snapshot.user.lastName,
                            fullName = fullName ?: snapshot.user.fullName,
                            phoneNumber = phoneNumber.orNullIfBlank() ?: snapshot.user.phoneNumber,
                        )
                    )
                )
            }

            response
        } catch (e: HttpException) {
            throw e.asApiError(UPDATE_FAILED_MESSAGE)
        }
    }

    // endregion

    // region Location
    override suspend fun getUserLocation(): UserLocationResponse =
        apiRead { apiService.getUserLocation() }
    // endregion
}
