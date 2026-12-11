package io.esimplified.sdk.repository

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.auth.DefaultSessionManager
import io.esimplified.sdk.fake.FakeSecureStorage
import io.esimplified.sdk.model.CustomerDetails
import io.esimplified.sdk.model.Destination
import io.esimplified.sdk.model.PaymentRequest
import io.esimplified.sdk.model.VerifyEmailResponse
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.network.SdkError
import io.esimplified.sdk.repository.impl.FaqAndSupportRepositoryImpl
import io.esimplified.sdk.repository.impl.LocalizationRepositoryImpl
import io.esimplified.sdk.repository.impl.MarketingRepositoryImpl
import io.esimplified.sdk.repository.impl.OrdersRepositoryImpl
import io.esimplified.sdk.repository.impl.PackagesRepositoryImpl
import io.esimplified.sdk.repository.impl.PaymentsRepositoryImpl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create

class ClientReadyContractTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var apiService: ApiService
    private lateinit var cache: SdkCache
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        cache = SdkCache()
        apiService = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
    }

    // region Plain reads throw when there is no data
    @Test
    fun `fetchTerms throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { FaqAndSupportRepositoryImpl(apiService, cache).fetchTerms("en") }
    }

    @Test
    fun `fetchPrivacy throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { FaqAndSupportRepositoryImpl(apiService, cache).fetchPrivacy("en") }
    }

    @Test
    fun `fetchFaqs throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { FaqAndSupportRepositoryImpl(apiService, cache).fetchFaqs("en") }
    }

    @Test
    fun `fetchDestinationFaqs throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { FaqAndSupportRepositoryImpl(apiService, cache).fetchDestinationFaqs("france") }
    }

    @Test
    fun `fetchLocalization throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { LocalizationRepositoryImpl(apiService, cache).fetchLocalization() }
    }

    @Test
    fun `fetchPromos throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { MarketingRepositoryImpl(apiService, cache).fetchPromos("en") }
    }

    @Test
    fun `getPackagesPage throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { PackagesRepositoryImpl(apiService, cache).getPackagesPage(Destination(code = "FR")) }
    }

    @Test
    fun `getOrdersPage throws when nothing is cached and the request fails`() = runTest {
        failNext(500)

        assertApiError(500) { OrdersRepositoryImpl(apiService, cache).getOrdersPage() }
    }

    @Test
    fun `a plain read returns the cached copy when the refresh fails`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"promos":[{"slug":"summer","title":"Summer"}]}"""))
        failNext(500)
        val repository = MarketingRepositoryImpl(apiService, cache)

        repository.fetchPromos("en")
        val promos = repository.fetchPromos("en", forceRefresh = true)

        assertEquals("summer", promos.single().slug)
    }

    @Test
    fun `the Result read still returns an empty value with the failure`() = runTest {
        failNext(500)

        val result = MarketingRepositoryImpl(apiService, cache).fetchPromosResult("en")

        assertTrue(result.value.isEmpty())
        assertTrue(result.failure is SdkError.ApiError)
    }
    // endregion

    // region Writes throw
    @Test
    fun `trackOrder throws when the server refuses it`() = runTest {
        failNext(404)

        assertApiError(404) { OrdersRepositoryImpl(apiService, cache).trackOrder("order-1") }
    }

    @Test
    fun `trackOrder posts to the order`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200))

        OrdersRepositoryImpl(apiService, cache).trackOrder("order-1")

        val request = mockWebServer.takeRequest()
        assertEquals("POST", request.method)
        assertTrue(request.path!!.contains("customer/orders/order-1"))
    }

    @Test
    fun `a typed payment refusal keeps its status, message and type`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(402)
                .setBody("""{"type":"card_error","message":"Your card was declined.","detail":"declined"}""")
        )
        val repository = PaymentsRepositoryImpl(apiService, DefaultSessionManager(FakeSecureStorage()))

        val error = runCatching {
            repository.getPaymentIntent(
                PaymentRequest(
                    type = PaymentRequest.Type.BUY,
                    customer = CustomerDetails(email = "a@b.c"),
                    packageTypeId = 1,
                    paymentMethod = PaymentRequest.Method.STRIPE_INTENT,
                )
            )
        }.exceptionOrNull() as SdkError.ApiError

        assertEquals(402, error.statusCode)
        assertEquals("Your card was declined.", error.message)
        assertEquals("card_error", error.apiCode)
    }
    // endregion

    // region Email verification
    @Test
    fun `newlyVerified is read when the backend sends it`() {
        val response = json.decodeFromString<VerifyEmailResponse>(
            """{"email":"a@b.c","email_verified":true,"newly_verified":true}"""
        )

        assertEquals(true, response.newlyVerified)
    }

    @Test
    fun `newlyVerified is null when the backend leaves it out`() {
        val response = json.decodeFromString<VerifyEmailResponse>("""{"email":"a@b.c","email_verified":true}""")

        assertNull(response.newlyVerified)
    }
    // endregion

    private fun failNext(code: Int) {
        mockWebServer.enqueue(MockResponse().setResponseCode(code).setBody("""{"detail":"failed"}"""))
    }

    private suspend fun assertApiError(statusCode: Int, call: suspend () -> Any?) {
        val error = runCatching { call() }.exceptionOrNull()
        assertTrue("Expected an ApiError, got $error", error is SdkError.ApiError)
        assertEquals(statusCode, (error as SdkError.ApiError).statusCode)
    }
}
