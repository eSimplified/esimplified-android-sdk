package io.esimplified.sdk.network

import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.SdkLogger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue

class RedactingHttpLoggerTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var client: OkHttpClient
    private val logged = ConcurrentLinkedQueue<String>()

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        SdkLog.delegate = SdkLogger { _, message, _ -> logged.add(message) }
        client = OkHttpClient.Builder().addInterceptor(RedactingHttpLogger()).build()
    }

    @After
    fun teardown() {
        SdkLog.resetForTesting()
        mockWebServer.shutdown()
    }

    // region Response bodies
    @Test
    fun `tokens in a json response are not logged and the rest is`() {
        val body = respondWith(
            """{"access_token":"SECRET-ACCESS","refresh_token":"SECRET-REFRESH","expires_in":3600}""",
            contentType = "application/json",
        )

        assertEquals("""{"access_token":"SECRET-ACCESS","refresh_token":"SECRET-REFRESH","expires_in":3600}""", body)
        assertNothingSecretLogged()
        assertTrue(logged.any { it.contains("\"expires_in\":3600") })
    }

    @Test
    fun `a json response that is cut off is not logged`() {
        respondWith(
            """{"access_token":"SECRET-ACCESS","refresh_token":"SECRET-REFRESH","user":{"email":"private@example.com"""",
            contentType = "application/json",
        )

        assertNothingSecretLogged()
        assertTrue(logged.any { it.contains("not valid JSON, 102 bytes") })
    }

    @Test
    fun `tokens in a json response served without a content type are not logged`() {
        respondWith("""{"access_token":"SECRET-ACCESS","refresh_token":"SECRET-REFRESH"}""", contentType = null)

        assertNothingSecretLogged()
    }

    @Test
    fun `a json response that is a bare value is logged as it is`() {
        listOf("true", "42", "null", "\"done\"").forEach { value ->
            logged.clear()

            val body = respondWith(value, contentType = "application/json")

            assertEquals(value, body)
            assertTrue("Expected $value in $logged", logged.any { it.endsWith(" $value") })
        }
    }

    @Test
    fun `a plain text response is logged as it is`() {
        respondWith("Service is restarting", contentType = "text/plain")

        assertTrue(logged.any { it.endsWith(" Service is restarting") })
    }
    // endregion

    // region Request bodies
    @Test
    fun `a password in a json request is not logged`() {
        mockWebServer.enqueue(MockResponse().setBody("{}").setHeader("Content-Type", "application/json"))
        val request = Request.Builder()
            .url(mockWebServer.url("/api/v2/auth/token/"))
            .post("""{"username":"someone","password":"SECRET-PASSWORD"}""".toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { it.body?.string() }

        assertFalse(logged.any { it.contains("SECRET-PASSWORD") })
        assertTrue(logged.any { it.contains("\"username\":\"someone\"") })
    }
    // endregion

    // region Addresses
    @Test
    fun `a token in the address is not logged and the rest of the address is`() {
        mockWebServer.enqueue(MockResponse().setBody("{}").setHeader("Content-Type", "application/json"))
        val request = Request.Builder()
            .url(mockWebServer.url("/api/v2/customer/verify/?token=SECRET-TOKEN&email=private%40example.com&limit=5"))
            .build()

        client.newCall(request).execute().use { it.body?.string() }

        val seen = logged.joinToString(" ")
        assertFalse(seen, "SECRET-TOKEN" in seen)
        assertFalse(seen, "private" in seen)
        assertTrue(seen, "/api/v2/customer/verify/" in seen)
        assertTrue(seen, "limit=5" in seen)
        assertEquals("SECRET-TOKEN", mockWebServer.takeRequest().requestUrl?.queryParameter("token"))
    }

    @Test
    fun `phone numbers in a json response are not logged`() {
        respondWith(
            """{"mobile_number":"+27820000001","phone":"+27820000002","pin":"4321","country":"ZA"}""",
            contentType = "application/json",
        )

        val seen = logged.joinToString(" ")
        assertFalse(seen, "+2782" in seen)
        assertFalse(seen, "4321" in seen)
        assertTrue(seen, "\"country\":\"ZA\"" in seen)
    }
    // endregion

    private fun respondWith(body: String, contentType: String?): String? {
        val response = MockResponse().setBody(body)
        contentType?.let { response.setHeader("Content-Type", it) }
        mockWebServer.enqueue(response)
        val request = Request.Builder().url(mockWebServer.url("/api/v2/customer/")).build()
        return client.newCall(request).execute().use { it.body?.string() }
    }

    private fun assertNothingSecretLogged() {
        val seen = logged.joinToString(" ")
        assertEquals(
            "access token=false refresh token=false email=false",
            "access token=${"SECRET-ACCESS" in seen} refresh token=${"SECRET-REFRESH" in seen}" +
                " email=${"private@example.com" in seen}",
        )
    }
}
