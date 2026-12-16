package io.esimplified.sdk.model

import io.esimplified.sdk.SdkConfig
import io.esimplified.sdk.SdkEnvironment
import io.esimplified.sdk.auth.RefreshedTokens
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretsStayOutOfPrintedModelsTest {

    @Test
    fun `refreshed tokens print their lifetime and no token`() {
        val printed = RefreshedTokens("SECRET-ACCESS", "SECRET-REFRESH", 3600).toString()

        assertNoSecret(printed)
        assertTrue(printed, "3600" in printed)
    }

    @Test
    fun `refreshed tokens with the same values are still equal`() {
        assertTrue(RefreshedTokens("a", "r", 60) == RefreshedTokens("a", "r", 60))
        assertFalse(RefreshedTokens("a", "r", 60) == RefreshedTokens("other", "r", 60))
    }

    @Test
    fun `the sdk config prints no client secret or waf token`() {
        val printed = SdkConfig(
            environment = SdkEnvironment.PRODUCTION,
            clientName = "acme",
            clientId = "client-id",
            clientSecret = "SECRET-CLIENT",
            awsWafToken = "SECRET-WAF",
        ).toString()

        assertNoSecret(printed)
        assertTrue(printed, "acme" in printed)
        assertTrue(printed, "PRODUCTION" in printed)
    }

    @Test
    fun `request and payment models print no password, token or key`() {
        val printed = listOf(
            CustomerDetails(id = "customer-1", email = "private@example.com", password = "SECRET-PASSWORD"),
            CustomerChangePassword(id = "customer-1", token = "SECRET-RESET", password = "SECRET-PASSWORD", newPassword = "SECRET-NEW"),
            PaymentMethodSetupIntent(clientSecret = "SECRET-CLIENT", customerId = "customer-1", publishableKey = "SECRET-KEY"),
            Transaction(uri = "SECRET-INTENT", orderId = "order-1", ephemeralKey = "SECRET-EPHEMERAL", publishableKey = "SECRET-KEY"),
            VerifyEmailRequest(email = "private@example.com", token = "SECRET-TOKEN", code = "SECRET-CODE"),
            VisaRewardsIframeResponse(token = "SECRET-TOKEN", iframeUrl = "https://example.com/?t=SECRET-URL"),
        ).joinToString(" ")

        assertNoSecret(printed)
        assertFalse(printed, "private@example.com" in printed)
        assertTrue(printed, "customer-1" in printed)
        assertTrue(printed, "order-1" in printed)
    }

    private fun assertNoSecret(printed: String) {
        assertFalse(printed, "SECRET" in printed)
    }
}
