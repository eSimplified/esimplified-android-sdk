package io.esimplified.sdk.auth

interface TokenRefresher {
    suspend fun refreshTokens(): RefreshedTokens
}

data class RefreshedTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
) {
    override fun toString(): String = "RefreshedTokens(expiresInSeconds=$expiresInSeconds)"
}
