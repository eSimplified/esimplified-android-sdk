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
        private val SESSION_ENDING_CODES = setOf(400, 401, 403)
    }

    // region Authentication
    override suspend fun login(email: String, password: String): GetTokenResponse = apiRead {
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
        body
    }

    override suspend fun loginWithRefreshToken(refreshToken: String): Customer = apiRead {
        SdkLog.d("Refreshing token")
        val response = apiService.getAuthToken(
            grantType = "refresh_token",
            refreshToken = refreshToken
        )

        SdkLog.d("Refresh response code: ${response.code()}")

        if (!response.isSuccessful) {
            SdkLog.e("Token refresh failed [${response.code()}]")
            if (response.code() in SESSION_ENDING_CODES) endSession()
            val errorBody = ApiErrorMessage.body(response.errorBody())
            throw apiRejection(
                ApiErrorMessage.parseOrNull(errorBody),
                response.message(),
                response.code(),
                apiCode = ApiErrorMessage.code(errorBody),
            )
        }

        val body = response.body() ?: endSession()

        if (!body.error.isNullOrEmpty() || !body.detail.isNullOrEmpty()) endSession()

        val user = body.user ?: endSession()
        val accessToken = body.accessToken ?: endSession()

        val auth = Auth.Authenticated(
            user = user,
            accessToken = accessToken,
            refreshToken = body.refreshToken?.takeIf { it.isNotEmpty() } ?: refreshToken,
            expires = calculateExpiration(body.expiresIn)
        )
        sessionManager.save(auth)

        SdkLog.d("Token refresh successful")
        user
    }

    private fun endSession(): Nothing {
        sessionManager.onAuthenticationFailed()
        cache.clear()
        throw SdkError.AuthenticationRequired()
    }

    override suspend fun signInWithGoogle(
        email: String,
        firstName: String,
        lastName: String,
        fullName: String,
        phoneNumber: String,
        providerAccountId: String,
        idToken: String
    ): GetTokenResponse = apiRead {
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

            response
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
    ): ProfileResponse = apiRead {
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

        response
    }
    // endregion

    // region Password Management
    override suspend fun forgotPassword(email: String): CustomerForgetPasswordResponse =
        apiRead { apiService.forgetPassword(CustomerForgetPassword(email = email)) }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): ChangePasswordResponse = apiRead {
        val auth = sessionManager.getAuthState()
        val userId = if (auth is Auth.Authenticated) auth.user.id else ""

        val response = apiService.changePassword(
            CustomerChangePassword(id = userId, password = currentPassword, newPassword = newPassword)
        )
        if (!response.detail.isNullOrEmpty()) {
            throw apiRejection(response.detail)
        }
        response
    }

    override suspend fun resetPassword(
        email: String,
        token: String,
        newPassword: String
    ): ChangePasswordResponse = apiRead {
        val response = apiService.changePassword(
            CustomerChangePassword(email = email, token = token, newPassword = newPassword)
        )
        if (!response.detail.isNullOrEmpty()) {
            throw apiRejection(response.detail)
        }
        response
    }
    // endregion

    // region Email Verification
    override suspend fun verifyEmail(
        email: String,
        token: String?,
        orderUUID: String?,
        code: String?,
    ): VerifyEmailResponse = apiRead {
        try {
            val response = apiService.verifyEmail(
                VerifyEmailRequest(email = email, token = token, orderUUID = orderUUID, code = code)
            )
            if (!response.isVerified) {
                throw apiRejection(response.detail, EMAIL_VERIFICATION_FAILED_MESSAGE)
            }
            response
        } catch (e: HttpException) {
            throw e.asApiError(EMAIL_VERIFICATION_FAILED_MESSAGE)
        }
    }
    // endregion

    // region Profile
    override suspend fun deleteProfile(): io.esimplified.sdk.model.DeleteProfileResponse =
        apiRead { apiService.deleteProfile() }.also { cache.clear() }
    // endregion


    // region Session
    override suspend fun logout() {
        try {
            apiRead { sessionManager.save(Auth.Unauthenticated) }
        } finally {
            cache.clear()
        }
        SdkLog.d("Logged out and cleared all cached responses")
    }
    // endregion

    // region Private Helpers
    private fun calculateExpiration(expiresIn: Int): LocalDateTime {
        return LocalDateTime.now().plusSeconds(expiresIn.toLong())
    }

    // endregion
}
