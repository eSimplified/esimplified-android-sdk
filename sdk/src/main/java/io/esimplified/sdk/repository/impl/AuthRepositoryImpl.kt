package io.esimplified.sdk.repository.impl

import io.esimplified.sdk.network.SdkError

import io.esimplified.sdk.repository.AuthRepository
import io.esimplified.sdk.repository.apiRead
import io.esimplified.sdk.repository.apiRejection
import io.esimplified.sdk.repository.asApiError

import io.esimplified.sdk.model.ChangePasswordResponse
import io.esimplified.sdk.model.CustomerChangePassword
import io.esimplified.sdk.model.CustomerDetails
import io.esimplified.sdk.model.CustomerForgetPassword
import io.esimplified.sdk.model.CustomerForgetPasswordResponse
import io.esimplified.sdk.model.ProfileResponse
import io.esimplified.sdk.model.VerifyEmailRequest
import io.esimplified.sdk.model.VerifyEmailResponse
import io.esimplified.sdk.model.GetTokenResponse
import io.esimplified.sdk.model.Customer
import io.esimplified.sdk.network.ApiErrorMessage
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.SecureStorageProvider
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import io.esimplified.sdk.SdkLog
import java.time.LocalDateTime

internal class AuthRepositoryImpl(
    private val apiService: ApiService,
    private val sessionManager: SessionManager,
    private val secureStorage: SecureStorageProvider,
    private val cache: SdkCache
) : AuthRepository {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    companion object {
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_EMAIL = "email"
        private const val UPDATE_FAILED_MESSAGE = "Update failed"
        private const val LOGIN_FAILED_MESSAGE = "Login failed"
        private const val GOOGLE_SIGN_IN_FAILED_MESSAGE = "Google sign-in failed"
        private const val EMAIL_VERIFICATION_FAILED_MESSAGE = "Email verification failed"
    }

    // region Authentication
    override suspend fun login(email: String, password: String): GetTokenResponse {
        SdkLog.d("Login attempt")
        val response = apiService.getAuthToken(
            grantType = "password",
            username = email,
            password = password
        )

        SdkLog.d("Login response code: ${response.code()}")

        if (!response.isSuccessful) {
            val errorBody = response.errorBody()?.string().orEmpty()
            SdkLog.e("Login failed [${response.code()}]")
            val errorResponse = runCatching { json.decodeFromString<GetTokenResponse>(errorBody) }.getOrNull()
            val message = errorResponse?.description ?: errorResponse?.detail ?: errorResponse?.error
            throw apiRejection(
                message,
                LOGIN_FAILED_MESSAGE,
                response.code(),
                apiCode = ApiErrorMessage.code(errorBody) ?: errorResponse?.error,
            )
        }

        val body = response.body() ?: throw apiRejection(null, LOGIN_FAILED_MESSAGE)

        if (!body.error.isNullOrEmpty() || !body.detail.isNullOrEmpty()) {
            throw apiRejection(body.description ?: body.detail, LOGIN_FAILED_MESSAGE)
        }

        val user = body.user ?: throw apiRejection(null, LOGIN_FAILED_MESSAGE)
        val accessToken = body.accessToken ?: throw apiRejection(null, LOGIN_FAILED_MESSAGE)

        val auth = Auth.Authenticated(
            user = user,
            accessToken = accessToken,
            refreshToken = body.refreshToken ?: "",
            expires = calculateExpiration(body.expiresIn)
        )
        sessionManager.save(auth)

        SdkLog.d("Login successful")
        return body
    }

    override suspend fun loginWithRefreshToken(refreshToken: String): Customer {
        SdkLog.d("Refreshing token")
        val response = apiService.getAuthToken(
            grantType = "refresh_token",
            refreshToken = refreshToken
        )

        SdkLog.d("Refresh response code: ${response.code()}")

        if (!response.isSuccessful) {
            val errorBody = response.errorBody()?.string().orEmpty()
            SdkLog.e("Token refresh failed [${response.code()}]")
            sessionManager.onAuthenticationFailed()
            throw SdkError.AuthenticationRequired()
        }

        val body = response.body() ?: run {
            sessionManager.onAuthenticationFailed()
            throw SdkError.AuthenticationRequired()
        }

        if (!body.error.isNullOrEmpty() || !body.detail.isNullOrEmpty()) {
            sessionManager.onAuthenticationFailed()
            throw SdkError.AuthenticationRequired()
        }

        val user = body.user ?: run {
            sessionManager.onAuthenticationFailed()
            throw SdkError.AuthenticationRequired()
        }
        val accessToken = body.accessToken ?: run {
            sessionManager.onAuthenticationFailed()
            throw SdkError.AuthenticationRequired()
        }

        val auth = Auth.Authenticated(
            user = user,
            accessToken = accessToken,
            refreshToken = body.refreshToken?.takeIf { it.isNotEmpty() } ?: refreshToken,
            expires = calculateExpiration(body.expiresIn)
        )
        sessionManager.save(auth)

        SdkLog.d("Token refresh successful")
        return user
    }

    override suspend fun signInWithGoogle(
        email: String,
        firstName: String,
        lastName: String,
        fullName: String,
        phoneNumber: String,
        providerAccountId: String,
        idToken: String
    ): GetTokenResponse {
        try {
            val response = apiService.getSignInWith(
                email = email,
                firstName = firstName,
                lastName = lastName,
                provider = "google",
                providerAccountId = providerAccountId,
                fullName = fullName,
                phoneNumber = phoneNumber,
                grantType = "client_credentials",
                idToken = idToken,
                sender = "android"
            )

            if (!response.error.isNullOrEmpty() || !response.detail.isNullOrEmpty()) {
                throw apiRejection(response.description ?: response.detail, GOOGLE_SIGN_IN_FAILED_MESSAGE)
            }

            val user = response.user ?: throw apiRejection(null, GOOGLE_SIGN_IN_FAILED_MESSAGE)
            val accessToken = response.accessToken ?: throw apiRejection(null, GOOGLE_SIGN_IN_FAILED_MESSAGE)

            val auth = Auth.Authenticated(
                user = user,
                accessToken = accessToken,
                refreshToken = response.refreshToken ?: "",
                expires = calculateExpiration(response.expiresIn)
            )
            sessionManager.save(auth)

            return response
        } catch (e: HttpException) {
            throw e.asApiError(GOOGLE_SIGN_IN_FAILED_MESSAGE)
        }
    }
    // endregion

    // region Registration
    override suspend fun register(
        email: String,
        password: String,
        firstName: String,
        lastName: String,
        phoneNumber: String,
        marketingConsent: Boolean?,
        referredBy: String?,
        loyaltyElection: String?
    ): ProfileResponse {
        try {
            val response = apiService.register(
                CustomerDetails(
                    email = email,
                    password = password,
                    firstName = firstName,
                    lastName = lastName,
                    fullName = "$firstName $lastName",
                    phoneNumber = phoneNumber,
                    marketingConsent = marketingConsent,
                    referredBy = referredBy,
                    loyaltyElection = loyaltyElection
                )
            )

            if (!response.detail.isNullOrEmpty()) {
                throw apiRejection(response.detail)
            }

            return response
        } catch (e: HttpException) {
            throw e.asApiError()
        }
    }
    // endregion

    // region Password Management
    override suspend fun forgotPassword(email: String): CustomerForgetPasswordResponse {
        try {
            return apiService.forgetPassword(CustomerForgetPassword(email = email))
        } catch (e: HttpException) {
            throw e.asApiError()
        }
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): ChangePasswordResponse {
        val auth = sessionManager.getAuthState()
        val userId = if (auth is Auth.Authenticated) auth.user.id else ""

        try {
            val response = apiService.changePassword(
                CustomerChangePassword(id = userId, password = currentPassword, newPassword = newPassword)
            )
            if (!response.detail.isNullOrEmpty()) {
                throw apiRejection(response.detail)
            }
            return response
        } catch (e: HttpException) {
            throw e.asApiError()
        }
    }

    override suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String
    ): ChangePasswordResponse {
        try {
            val response = apiService.changePassword(
                CustomerChangePassword(email = email, token = token, newPassword = newPassword)
            )
            if (!response.detail.isNullOrEmpty()) {
                throw apiRejection(response.detail)
            }
            return response
        } catch (e: HttpException) {
            throw e.asApiError()
        }
    }
    // endregion

    // region Email Verification
    override suspend fun verifyEmail(
        email: String,
        token: String?,
        orderUUID: String?,
        code: String?,
    ): VerifyEmailResponse {
        try {
            val response = apiService.verifyEmail(
                VerifyEmailRequest(email = email, token = token, orderUUID = orderUUID, code = code)
            )
            if (!response.isVerified) {
                throw apiRejection(response.detail, EMAIL_VERIFICATION_FAILED_MESSAGE)
            }
            return response
        } catch (e: HttpException) {
            throw e.asApiError(EMAIL_VERIFICATION_FAILED_MESSAGE)
        }
    }
    // endregion

    // region Profile
    override suspend fun deleteProfile(): io.esimplified.sdk.model.DeleteProfileResponse =
        apiRead { apiService.deleteProfile() }
    // endregion


    // region Session
    override suspend fun logout() {
        sessionManager.save(Auth.Unauthenticated)
        cache.clear()
        SdkLog.d("Logged out and cleared all cached responses")
    }
    // endregion

    // region Private Helpers
    private fun calculateExpiration(expiresIn: Int): LocalDateTime {
        return LocalDateTime.now().plusSeconds(expiresIn.toLong())
    }

    // endregion
}
