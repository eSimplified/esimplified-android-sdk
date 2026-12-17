package io.esimplified.sdk.network

import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.auth.Auth
import io.esimplified.sdk.auth.SessionManager
import io.esimplified.sdk.auth.TokenRefresher
import io.esimplified.sdk.auth.RefreshedTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import io.esimplified.sdk.model.GetTokenResponse
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.redactedPath
import java.io.IOException
import java.io.InterruptedIOException
import java.time.LocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class SdkAuthInterceptor(
    private val sessionManager: SessionManager,
    private val config: SdkConfig,
    private val tokenRefresher: TokenRefresher? = null,
    private val hookTimeout: Duration = HOOK_TIMEOUT,
) : Interceptor {

    private val json = Json { ignoreUnknownKeys = true }
    private val refreshLock = Any()
    private val hookScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var issuedToken: IssuedToken? = null
    @Volatile private var lastRefreshFailure: RefreshFailure? = null
    private var abandonedHook: Job? = null

    private class IssuedToken(val accessToken: String, val lifetimeSeconds: Long)

    private class RefreshFailure(val accessToken: String, val at: Long, val cause: IOException)

    private sealed interface RefreshOutcome {
        data object Success : RefreshOutcome
        data object AuthRejected : RefreshOutcome
        data object SessionEnded : RefreshOutcome
        data class Retryable(val cause: IOException) : RefreshOutcome
    }

    init {
        SdkLog.d("SdkAuthInterceptor initialized — authUrl: ${config.baseUrl}")
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val isAuthTokenEndpoint = originalRequest.url.toString().contains("auth/token")

        var authState = sessionManager.getAuthState()

        SdkLog.d(
            "Request: ${originalRequest.method} ${originalRequest.url.encodedPath.redactedPath()}" +
                " | authState: ${authState::class.simpleName}"
        )

        val initial = authState
        if (initial is Auth.Authenticated && !isAuthTokenEndpoint && isDueForRenewal(initial)) {
            SdkLog.d("Token near expiry — proactive refresh")
            val waitingSince = System.nanoTime()
            authState = synchronized(refreshLock) {
                val current = sessionManager.getAuthState() as? Auth.Authenticated
                    ?: throw SdkError.AuthenticationRequired()
                if (current.user.id != initial.user.id) throw SdkError.AuthenticationRequired()
                if (isDueForRenewal(current)) renew(chain, current, waitingSince) else current
            }
        }

        val requestBuilder = originalRequest.newBuilder()
        val credentials = "${config.clientId}:${config.clientSecret}".toByteArray().encodeBase64()

        when {
            isAuthTokenEndpoint -> {
                requestBuilder.header("authorization", "Basic $credentials")
                SdkLog.d("Auth token endpoint -> keeping Basic auth")
            }
            authState is Auth.Authenticated && (authState as Auth.Authenticated).accessToken.isNotEmpty() -> {
                requestBuilder.header("authorization", "Bearer ${(authState as Auth.Authenticated).accessToken}")
                SdkLog.d("Authenticated request -> using Bearer token")
            }
            else -> {
                requestBuilder.header("authorization", "Basic $credentials")
                SdkLog.d("Unauthenticated request -> using Basic auth")
            }
        }

        requestBuilder.applySecurityHeaders()

        val customHeaders = config.customHeadersProvider?.let { provider ->
            try { provider() } catch (_: Exception) { null }
        }
        if (authState is Auth.Authenticated) {
            val auth = authState as Auth.Authenticated
            if (customHeaders?.containsKey("accept-currency") != true) {
                auth.user.preferredCurrency?.takeIf { it.isNotEmpty() }?.let {
                    requestBuilder.addHeader("accept-currency", it)
                }
            }
            if (customHeaders?.containsKey("accept-language") != true) {
                auth.user.preferredLanguage?.takeIf { it.isNotEmpty() }?.let {
                    requestBuilder.addHeader("accept-language", it)
                }
            }
        }

        val response = chain.proceed(requestBuilder.build())
        SdkLog.d("Response: ${response.code} for ${originalRequest.url.encodedPath.redactedPath()}")

        if (response.code == 403 && response.carriesApiCode()) {
            SdkLog.d("403 carries an API code -> server decision, handing it to the caller without a retry")
            return response
        }

        val sent = authState
        if ((response.code == 401 || response.code == 403) && sent is Auth.Authenticated && !isAuthTokenEndpoint) {
            SdkLog.w("Got ${response.code} -> attempting reactive token refresh")
            response.close()

            val waitingSince = System.nanoTime()
            val renewed = synchronized(refreshLock) {
                val current = sessionManager.getAuthState() as? Auth.Authenticated
                    ?: throw SdkError.AuthenticationRequired()
                if (current.user.id != sent.user.id) throw SdkError.AuthenticationRequired()
                if (current.accessToken != sent.accessToken && current.accessToken.isNotEmpty()) {
                    SdkLog.d("Token already refreshed by another thread")
                    current
                } else {
                    renew(chain, current, waitingSince)
                }
            }
            return chain.proceed(rebuildRequest(originalRequest, renewed))
        }

        return response
    }

    private fun isDueForRenewal(auth: Auth.Authenticated): Boolean {
        val lifetime = issuedToken?.takeIf { it.accessToken == auth.accessToken }?.lifetimeSeconds
            ?: return auth.isExpired
        val window = minOf(EARLY_RENEWAL_SECONDS, lifetime / EARLY_RENEWAL_LIFETIME_DIVISOR)
        return LocalDateTime.now().plusSeconds(window).isAfter(auth.expires)
    }

    private fun renew(chain: Interceptor.Chain, from: Auth.Authenticated, waitingSince: Long): Auth.Authenticated {
        lastRefreshFailure
            ?.takeIf { it.accessToken == from.accessToken && it.at - waitingSince >= 0 }
            ?.let { throw it.cause }
        return when (val outcome = attemptTokenRefresh(chain, from)) {
            RefreshOutcome.Success -> sessionManager.getAuthState() as? Auth.Authenticated ?: endSession()
            is RefreshOutcome.Retryable -> {
                lastRefreshFailure = RefreshFailure(from.accessToken, System.nanoTime(), outcome.cause)
                throw outcome.cause
            }
            RefreshOutcome.SessionEnded -> throw SdkError.AuthenticationRequired()
            RefreshOutcome.AuthRejected -> {
                lastRefreshFailure = RefreshFailure(from.accessToken, System.nanoTime(), SdkError.AuthenticationRequired())
                endSession()
            }
        }
    }

    private fun endSession(): Nothing {
        try {
            sessionManager.onAuthenticationFailed()
        } catch (failure: Throwable) {
            SdkLog.e("onAuthenticationFailed threw", failure)
        }
        throw SdkError.AuthenticationRequired()
    }

    private fun attemptTokenRefresh(chain: Interceptor.Chain, authState: Auth.Authenticated): RefreshOutcome {
        tokenRefresher?.let { return refreshWithHook(it, authState) }
        if (authState.refreshToken.isEmpty()) {
            SdkLog.e("No refresh token to refresh with — ending the session")
            return RefreshOutcome.AuthRejected
        }

        val refreshResponse = try {
            chain.proceed(createRefreshRequest(authState))
        } catch (failure: Throwable) {
            SdkLog.e("Refresh network error", failure)
            return RefreshOutcome.Retryable(failure.asIoFailure("Token refresh could not be sent"))
        }

        return try {
            SdkLog.d("Refresh response: ${refreshResponse.code}")
            if (refreshResponse.isSuccessful) {
                val tokens = parseTokenResponse(refreshResponse)
                val base = sessionManager.getAuthState() as? Auth.Authenticated
                    ?: return RefreshOutcome.SessionEnded
                if (base.user.id != authState.user.id || base.refreshToken != authState.refreshToken) {
                    SdkLog.w("The session changed during the refresh — discarding its result")
                    return RefreshOutcome.SessionEnded
                }
                val accessToken = tokens.accessToken ?: ""
                val lifetime = tokens.expiresIn.toLong().coerceIn(0L, MAX_LIFETIME_SECONDS)
                sessionManager.save(
                    base.copy(
                        expires = LocalDateTime.now().plusSeconds(lifetime),
                        accessToken = accessToken,
                        refreshToken = tokens.refreshToken?.takeIf { it.isNotEmpty() } ?: authState.refreshToken
                    )
                )
                issuedToken = IssuedToken(accessToken, lifetime)
                RefreshOutcome.Success
            } else if (refreshResponse.code in AUTH_REJECTING_CODES) {
                SdkLog.e("Refresh rejected with ${refreshResponse.code} — ending the session")
                RefreshOutcome.AuthRejected
            } else {
                val body = readBody(refreshResponse)
                val message = ApiErrorMessage.parseOrNull(body)
                    ?: refreshResponse.message.ifEmpty { ApiErrorMessage.FALLBACK }
                SdkLog.e("Refresh failed with ${refreshResponse.code} — keeping the session")
                RefreshOutcome.Retryable(
                    SdkError.ApiError(refreshResponse.code, message, ApiErrorMessage.code(body))
                )
            }
        } catch (failure: Throwable) {
            SdkLog.e("Refresh response could not be used", failure)
            RefreshOutcome.Retryable(failure.asIoFailure("Token refresh could not be completed"))
        } finally {
            refreshResponse.close()
        }
    }

    private fun refreshWithHook(refresher: TokenRefresher, authState: Auth.Authenticated): RefreshOutcome {
        val tokens = try {
            runHook(refresher) ?: run {
                SdkLog.e("Token hook did not return within $hookTimeout — keeping the session")
                return RefreshOutcome.Retryable(InterruptedIOException("Token hook did not return within $hookTimeout"))
            }
        } catch (cancelled: CancellationException) {
            return RefreshOutcome.Retryable(IOException("Token hook was cancelled", cancelled))
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            return RefreshOutcome.Retryable(InterruptedIOException("Interrupted while waiting for the token hook"))
        } catch (failure: Throwable) {
            if (failure.keepsSessionAfterHook()) {
                SdkLog.e("Token hook could not reach its server — keeping the session", failure)
                return RefreshOutcome.Retryable(failure as IOException)
            }
            SdkLog.e("Token hook failed — ending the session", failure)
            return RefreshOutcome.AuthRejected
        }
        if (tokens.accessToken.isEmpty()) {
            SdkLog.e("Token hook returned an empty access token — ending the session")
            return RefreshOutcome.AuthRejected
        }
        return try {
            val base = sessionManager.getAuthState() as? Auth.Authenticated ?: return RefreshOutcome.SessionEnded
            if (base.user.id != authState.user.id) {
                SdkLog.w("Another customer signed in during the token hook — discarding its tokens")
                return RefreshOutcome.SessionEnded
            }
            val lifetime = tokens.expiresInSeconds.coerceIn(0L, MAX_LIFETIME_SECONDS)
            sessionManager.save(
                base.copy(
                    expires = LocalDateTime.now().plusSeconds(lifetime),
                    accessToken = tokens.accessToken,
                    refreshToken = tokens.refreshToken,
                )
            )
            issuedToken = IssuedToken(tokens.accessToken, lifetime)
            RefreshOutcome.Success
        } catch (failure: Throwable) {
            SdkLog.e("The token hook's tokens could not be saved", failure)
            RefreshOutcome.Retryable(failure.asIoFailure("The renewed session could not be saved"))
        }
    }

    private fun runHook(refresher: TokenRefresher): RefreshedTokens? {
        abandonedHook?.let { previous ->
            val finished = runBlocking { withTimeoutOrNull(hookTimeout) { previous.join() } } != null
            if (!finished) {
                SdkLog.e("The token hook that timed out earlier is still running — not calling it again")
                return null
            }
            abandonedHook = null
        }
        val pending = hookScope.async { refresher.refreshTokens() }
        return try {
            runBlocking { withTimeoutOrNull(hookTimeout) { pending.await() } }
        } finally {
            if (!pending.isCompleted) {
                pending.cancel()
                abandonedHook = pending
            }
        }
    }

    private fun Throwable.keepsSessionAfterHook(): Boolean = when (this) {
        is SdkError.AuthenticationRequired -> false
        is SdkError.ApiError -> statusCode !in AUTH_REJECTING_CODES
        is IOException -> true
        else -> false
    }

    private fun Throwable.asIoFailure(message: String): IOException =
        this as? IOException ?: IOException(message, this)

    private fun rebuildRequest(originalRequest: Request, authState: Auth.Authenticated): Request {
        val newBuilder = originalRequest.newBuilder()
        newBuilder.header("authorization", "Bearer ${authState.accessToken}")
        newBuilder.applySecurityHeaders()
        val customHeaders = config.customHeadersProvider?.let { provider ->
            try { provider() } catch (_: Exception) { null }
        }
        if (customHeaders?.containsKey("accept-currency") != true) {
            authState.user.preferredCurrency?.takeIf { it.isNotEmpty() }?.let {
                newBuilder.addHeader("accept-currency", it)
            }
        }
        if (customHeaders?.containsKey("accept-language") != true) {
            authState.user.preferredLanguage?.takeIf { it.isNotEmpty() }?.let {
                newBuilder.addHeader("accept-language", it)
            }
        }
        return newBuilder.build()
    }

    private fun Request.Builder.applySecurityHeaders() {
        val customHeaders = config.customHeadersProvider?.let { provider ->
            try { provider() } catch (_: Exception) { null }
        }

        val wafToken = customHeaders?.get("x-auth-validation")
            ?: config.awsWafToken
        if (wafToken.isNotEmpty()) {
            addHeader("x-auth-validation", wafToken)
        }

        customHeaders?.forEach { (key, value) ->
            if (key != "x-auth-validation") {
                addHeader(key, value)
            }
        }
    }

    private fun createRefreshRequest(authState: Auth.Authenticated): Request {
        val credentials = "${config.clientId}:${config.clientSecret}".toByteArray().encodeBase64()
        val formBody = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", config.clientId)
            .add("client_secret", config.clientSecret)
            .add("refresh_token", authState.refreshToken)
            .build()

        val builder = Request.Builder()
            .url("${config.baseUrl}/auth/token/")
            .header("authorization", "Basic $credentials")
            .post(formBody)

        builder.applySecurityHeaders()

        return builder.build()
    }

    private fun parseTokenResponse(response: Response): GetTokenResponse {
        val responseBody = response.body?.string()
            ?: throw IOException("Response body is null")
        return try {
            json.decodeFromString<GetTokenResponse>(responseBody)
        } catch (e: Exception) {
            throw IOException("The token response could not be read (${e::class.java.simpleName})")
        }
    }

    private fun readBody(response: Response): String? = ApiErrorMessage.body(response.body)

    private fun Response.carriesApiCode(): Boolean {
        val body = runCatching { peekBody(PEEK_BODY_LIMIT).string() }.getOrNull()
        return ApiErrorMessage.code(body) != null
    }

    internal companion object {
        val AUTH_REJECTING_CODES = setOf(400, 401, 403)
        const val PEEK_BODY_LIMIT = 64L * 1024L
        val HOOK_TIMEOUT: Duration = 60.seconds
        const val EARLY_RENEWAL_SECONDS = 300L
        const val EARLY_RENEWAL_LIFETIME_DIVISOR = 5L
        const val MAX_LIFETIME_SECONDS = 10L * 365L * 24L * 60L * 60L
    }
}

internal fun ByteArray.encodeBase64(): String =
    java.util.Base64.getEncoder().encodeToString(this)
