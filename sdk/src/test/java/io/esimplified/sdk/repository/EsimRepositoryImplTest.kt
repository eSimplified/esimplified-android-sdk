package io.esimplified.sdk.repository

import io.esimplified.sdk.network.SdkError
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.network.SdkCache
import io.esimplified.sdk.repository.impl.EsimRepositoryImpl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.create

class EsimRepositoryImplTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var apiService: ApiService
    private lateinit var cache: SdkCache

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        cache = SdkCache()

        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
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

    // region Cache keys
    @Test
    fun `the default list key carries the unset legacy and any primary sentinels`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims()

        assertTrue(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
    }

    @Test
    fun `showLegacy false changes the list key`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(showLegacy = false)

        assertTrue(cache.store.containsKey("esims_false_legacyfalse_primaryany_qrfalse"))
        assertFalse(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
    }

    @Test
    fun `showLegacy true changes the list key`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(showLegacy = true)

        assertTrue(cache.store.containsKey("esims_false_legacytrue_primaryany_qrfalse"))
        assertFalse(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
    }

    @Test
    fun `isPrimary true changes the list key`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(isPrimary = true)

        assertTrue(cache.store.containsKey("esims_false_legacyunset_primarytrue_qrfalse"))
    }

    @Test
    fun `isPrimary false changes the list key and is not the any sentinel`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(isPrimary = false)

        assertTrue(cache.store.containsKey("esims_false_legacyunset_primaryfalse_qrfalse"))
        assertFalse(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
    }

    @Test
    fun `an unset isPrimary caches separately from an explicit one`() = runTest {
        enqueueEmptyEsims()
        enqueueEmptyEsims()
        val repo = repo()

        repo.getActiveEsims()
        repo.getActiveEsims(isPrimary = true)

        assertEquals(2, mockWebServer.requestCount)
        assertTrue(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
        assertTrue(cache.store.containsKey("esims_false_legacyunset_primarytrue_qrfalse"))
    }

    @Test
    fun `each showLegacy value caches separately`() = runTest {
        enqueueEmptyEsims()
        enqueueEmptyEsims()
        enqueueEmptyEsims()
        val repo = repo()

        repo.getActiveEsims(showLegacy = null)
        repo.getActiveEsims(showLegacy = true)
        repo.getActiveEsims(showLegacy = false)

        assertEquals(3, mockWebServer.requestCount)
        assertEquals(3, cache.store.size)
        assertTrue(cache.store.containsKey("esims_false_legacyunset_primaryany_qrfalse"))
        assertTrue(cache.store.containsKey("esims_false_legacytrue_primaryany_qrfalse"))
        assertTrue(cache.store.containsKey("esims_false_legacyfalse_primaryany_qrfalse"))
    }

    @Test
    fun `an omitted showLegacy is never served the cached true or false list`() = runTest {
        enqueueJson(esimsBody("8931"))
        enqueueJson(esimsBody("8932"))
        enqueueJson(esimsBody("8933"))
        val repo = repo()

        val explicitTrue = repo.getActiveEsims(showLegacy = true)
        val explicitFalse = repo.getActiveEsims(showLegacy = false)
        val omitted = repo.getActiveEsims()

        assertEquals(3, mockWebServer.requestCount)
        assertEquals("8931", explicitTrue.single().iccid)
        assertEquals("8932", explicitFalse.single().iccid)
        assertEquals("8933", omitted.single().iccid)
    }

    @Test
    fun `repeating the same parameters serves the cached list`() = runTest {
        enqueueEmptyEsims()
        val repo = repo()

        repo.getActiveEsims(showLegacy = false, isPrimary = true)
        repo.getActiveEsims(showLegacy = false, isPrimary = true)

        assertEquals(1, mockWebServer.requestCount)
    }

    @Test
    fun `the archived list keeps its own key per parameter set`() = runTest {
        enqueueEmptyEsims()
        enqueueEmptyEsims()
        val repo = repo()

        repo.getActiveEsims(isPrimary = true)
        repo.getArchivedEsims(isPrimary = true)

        assertTrue(cache.store.containsKey("esims_false_legacyunset_primarytrue_qrfalse"))
        assertTrue(cache.store.containsKey("esims_true_legacyunset_primarytrue_qrfalse"))
    }
    // endregion

    // region Query parameters
    @Test
    fun `the list request omits show_legacy and is_primary when they are unset`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims()

        val path = mockWebServer.takeRequest().path
        assertNotNull(path)
        assertFalse(path!!.contains("show_legacy"))
        assertFalse(path.contains("is_primary"))
    }

    @Test
    fun `the list request sends show_legacy false when legacy is suppressed`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(showLegacy = false)

        assertTrue(mockWebServer.takeRequest().path!!.contains("show_legacy=false"))
    }

    @Test
    fun `the list request sends show_legacy true when legacy is asked for`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(showLegacy = true)

        assertTrue(mockWebServer.takeRequest().path!!.contains("show_legacy=true"))
    }

    @Test
    fun `the list result read omits show_legacy when it is unset`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsimsResult()

        assertFalse(mockWebServer.takeRequest().path!!.contains("show_legacy"))
    }

    @Test
    fun `getEsims omits show_legacy on both legs when it is unset`() = runTest {
        enqueueEmptyEsims()
        enqueueEmptyEsims()

        repo().getEsims()

        assertFalse(mockWebServer.takeRequest().path!!.contains("show_legacy"))
        assertFalse(mockWebServer.takeRequest().path!!.contains("show_legacy"))
    }

    @Test
    fun `getEsims sends show_legacy on both legs when it is set`() = runTest {
        enqueueEmptyEsims()
        enqueueEmptyEsims()

        repo().getEsims(showLegacy = true)

        assertTrue(mockWebServer.takeRequest().path!!.contains("show_legacy=true"))
        assertTrue(mockWebServer.takeRequest().path!!.contains("show_legacy=true"))
    }

    @Test
    fun `the list request sends is_primary when it is set`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims(isPrimary = true)

        assertTrue(mockWebServer.takeRequest().path!!.contains("is_primary=true"))
    }

    @Test
    fun `the list request sends the assigned date sort and the list limit`() = runTest {
        enqueueEmptyEsims()

        repo().getActiveEsims()

        val path = mockWebServer.takeRequest().path
        assertNotNull(path)
        assertTrue(path!!.contains("order_by=-assigned_date"))
        assertTrue(path.contains("limit=1000"))
    }

    @Test
    fun `the archived list request omits show_legacy entirely`() = runTest {
        enqueueEmptyEsims()

        repo().getArchivedEsims()

        val path = mockWebServer.takeRequest().path
        assertNotNull(path)
        assertTrue(path!!.contains("show_archived_esims=true"))
        assertFalse(path.contains("show_legacy"))
    }

    @Test
    fun `the archived result read omits show_legacy entirely`() = runTest {
        enqueueEmptyEsims()

        repo().getArchivedEsimsResult()

        val path = mockWebServer.takeRequest().path
        assertNotNull(path)
        assertTrue(path!!.contains("show_archived_esims=true"))
        assertFalse(path.contains("show_legacy"))
    }

    @Test
    fun `the archived list still sends show_legacy when a caller asks for it`() = runTest {
        enqueueEmptyEsims()

        repo().getArchivedEsims(showLegacy = true)

        assertTrue(mockWebServer.takeRequest().path!!.contains("show_legacy=true"))
    }


    @Test
    fun `the archived list request also sends the sort and the limit`() = runTest {
        enqueueEmptyEsims()

        repo().getArchivedEsims()

        val path = mockWebServer.takeRequest().path
        assertNotNull(path)
        assertTrue(path!!.contains("show_archived_esims=true"))
        assertTrue(path.contains("order_by=-assigned_date"))
        assertTrue(path.contains("limit=1000"))
    }
    // endregion

    // region Set primary
    @Test
    fun `updateEsim with isPrimary sends the is_primary field`() = runTest {
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", isPrimary = true)

        val request = mockWebServer.takeRequest()
        assertEquals("PUT", request.method)
        assertTrue(request.path!!.contains("/api/v2/customer/esims/8931/"))
        assertEquals("application/json", request.getHeader("Content-Type")?.substringBefore(";"))
        assertEquals("""{"is_primary":true}""", request.body.readUtf8())
    }

    @Test
    fun `updateEsim with isPrimary can clear the primary flag`() = runTest {
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", isPrimary = false)

        assertEquals("""{"is_primary":false}""", mockWebServer.takeRequest().body.readUtf8())
    }

    @Test
    fun `updateEsim with isPrimary drops every eSIM list and that detail entry`() = runTest {
        cache.set("esims_false_legacytrue_primaryany_qrfalse", listOf("active"))
        cache.set("esims_true_legacyfalse_primarytrue_qrfalse", listOf("archived"))
        cache.set("esim_details_8931_qrfalse", "details")
        cache.set("esim_details_9999_qrfalse", "other")
        cache.set("countries_all", listOf("ZA"))
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", isPrimary = true)

        assertNull(cache.getExpired<List<String>>("esims_false_legacytrue_primaryany_qrfalse"))
        assertNull(cache.getExpired<List<String>>("esims_true_legacyfalse_primarytrue_qrfalse"))
        assertNull(cache.getExpired<String>("esim_details_8931_qrfalse"))
        assertNotNull(cache.getExpired<String>("esim_details_9999_qrfalse"))
        assertNotNull(cache.getExpired<List<String>>("countries_all"))
    }

    @Test
    fun `updateEsim forwards isPrimary alongside the other fields`() = runTest {
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", name = "Trip", isPrimary = true)

        assertEquals("""{"esim_name":"Trip","is_primary":true}""", mockWebServer.takeRequest().body.readUtf8())
    }

    @Test
    fun `a rename sends only the name so the other flags are left alone`() = runTest {
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", name = "Trip")

        assertEquals("""{"esim_name":"Trip"}""", mockWebServer.takeRequest().body.readUtf8())
    }

    @Test
    fun `updateEsim without isPrimary sends no is_primary field`() = runTest {
        enqueueUpdateAccepted()

        repo().updateEsim(iccid = "8931", name = "Trip")

        assertFalse(mockWebServer.takeRequest().body.readUtf8().contains("is_primary"))
    }
    // endregion

    // region Update failures
    @Test
    fun `a rename rejected by the server throws with the parsed message`() = runTest {
        enqueueUpdateFailure(500, """{"message":"That name is already taken"}""")

        val error = runCatching { repo().updateEsim(iccid = "8931", name = "Trip") }.exceptionOrNull()

        assertEquals("That name is already taken", error?.message)
    }

    @Test
    fun `an archive rejected by the server throws with the parsed message`() = runTest {
        enqueueUpdateFailure(500, """{"detail":"eSIM cannot be archived"}""")

        val error =
            runCatching { repo().updateEsim(iccid = "8931", isArchived = true) }.exceptionOrNull()

        assertEquals("eSIM cannot be archived", error?.message)
    }

    @Test
    fun `an auto top up change rejected by the server throws with the parsed message`() = runTest {
        enqueueUpdateFailure(500, """{"auto_top_up":["No payment method on file"]}""")

        val error =
            runCatching { repo().updateEsim(iccid = "8931", isAutoTopUp = true) }.exceptionOrNull()

        assertEquals("Auto top up: No payment method on file", error?.message)
    }

    @Test
    fun `a set primary rejected by the server throws with the parsed message`() = runTest {
        enqueueUpdateFailure(500, """{"message":"Another eSIM is already primary"}""")

        val error = runCatching {
            repo().updateEsim(iccid = "8931", isPrimary = true)
        }.exceptionOrNull()

        assertEquals("Another eSIM is already primary", error?.message)
    }

    @Test
    fun `a failure with an unparseable body throws the fallback message`() = runTest {
        enqueueUpdateFailure(500, "")

        val error = runCatching { repo().updateEsim(iccid = "8931", name = "Trip") }.exceptionOrNull()

        assertEquals("Unknown error", error?.message)
    }

    @Test
    fun `a success message in another language is a success`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"message":"eSIM wurde erfolgreich aktualisiert"}""")
        )

        val error = runCatching { repo().updateEsim(iccid = "8931", name = "Trip") }.exceptionOrNull()

        assertNull(error)
    }

    @Test
    fun `a 200 with no body is a success`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200))

        val error = runCatching { repo().updateEsim(iccid = "8931", name = "Trip") }.exceptionOrNull()

        assertNull(error)
    }

    @Test
    fun `a refusal with a 400 and a detail throws that detail`() = runTest {
        enqueueUpdateFailure(400, """{"detail":"No payment method found for Auto Top Up. Please Top Up the eSIM and enable Auto Top Up"}""")

        val error = runCatching { repo().updateEsim(iccid = "8931", isAutoTopUp = true) }.exceptionOrNull()

        assertEquals(400, (error as? SdkError.ApiError)?.statusCode)
        assertEquals("No payment method found for Auto Top Up. Please Top Up the eSIM and enable Auto Top Up", error?.message)
    }

    @Test
    fun `a confirmed update throws nothing and still clears the cache`() = runTest {
        cache.set("esims_false_legacytrue_primaryany_qrfalse", listOf("active"))
        cache.set("esim_details_8931_qrfalse", "details")
        enqueueUpdateAccepted()

        val error = runCatching { repo().updateEsim(iccid = "8931", name = "Trip") }.exceptionOrNull()

        assertNull(error)
        assertNull(cache.getExpired<List<String>>("esims_false_legacytrue_primaryany_qrfalse"))
        assertNull(cache.getExpired<String>("esim_details_8931_qrfalse"))
    }
    // endregion

    private fun repo() = EsimRepositoryImpl(apiService, cache)

    private fun enqueueEmptyEsims() = enqueueJson("""{"count":0,"results":[]}""")

    private fun esimsBody(iccid: String) =
        """{"count":1,"results":[{"iccid":"$iccid","esim_name":null}]}"""

    private fun enqueueUpdateFailure(code: Int, body: String) = mockWebServer.enqueue(
        MockResponse().setResponseCode(code).setBody(body)
    )

    private fun enqueueUpdateAccepted() = mockWebServer.enqueue(
        MockResponse().setResponseCode(200).setBody("""{"message":"eSIM updated successfully"}""")
    )

    private fun enqueueJson(body: String) {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(body)
        )
    }
}
