package io.esimplified.sdk.repository

import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.model.ProfileResponse
import io.esimplified.sdk.model.UserLocationResponse

interface UserRepository {
    suspend fun fetchProfile(): Customer
    suspend fun updateProfile(
        firstName: String? = null,
        lastName: String? = null,
        phoneNumber: String? = null,
        email: String? = null,
        password: String? = null,
    ): ProfileResponse
    suspend fun updatePreferences(preferredLanguage: String?, preferredCurrency: String?): Customer
    suspend fun getUserLocation(): UserLocationResponse
}
