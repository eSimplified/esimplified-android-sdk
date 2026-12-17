package io.esimplified.sdk.auth

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.esimplified.sdk.model.Customer
import java.io.File
import java.security.KeyStore
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DefaultSecureStorageDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun resetStorage() {
        context.getSharedPreferences(DefaultSecureStorage.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteSharedPreferences(DefaultSecureStorage.PREFS_NAME)
        context.deleteSharedPreferences(DefaultSecureStorage.LEGACY_PREFS_NAME)
        KeyStore.getInstance(KeystoreCrypto.ANDROID_KEYSTORE).apply {
            load(null)
            deleteEntry(DefaultSecureStorage.AES_KEY_ALIAS)
            deleteEntry(DefaultSecureStorage.HMAC_KEY_ALIAS)
        }
    }

    @Test
    fun savesAndLoadsEveryType() {
        val storage = DefaultSecureStorage(context)
        storage.save("refresh-abc", "string")
        storage.save(true, "boolean")
        storage.save(42, "int")
        storage.save(1_700_000_000_000L, "long")
        storage.save(2.5f, "float")
        storage.secureSave("access-xyz", "secure")

        assertEquals("refresh-abc", storage.load("string", ""))
        assertEquals(true, storage.load<Boolean>("boolean", false))
        assertEquals(42, storage.load<Int>("int", 0))
        assertEquals(1_700_000_000_000L, storage.load<Long>("long", 0L))
        assertEquals(2.5f, storage.load<Float>("float", 0f), 0f)
        assertEquals("access-xyz", storage.secureLoad("secure", ""))
    }

    @Test
    fun valuesSurviveANewInstance() {
        DefaultSecureStorage(context).secureSave("access-xyz", "token")

        assertEquals("access-xyz", DefaultSecureStorage(context).secureLoad("token", ""))
    }

    @Test
    fun missingKeyOrWrongTypeReturnsTheDefault() {
        val storage = DefaultSecureStorage(context)
        storage.save("not-a-number", "value")

        assertEquals("fallback", storage.load("missing", "fallback"))
        assertEquals(7, storage.load<Int>("value", 7))
    }

    @Test
    fun storedFileHoldsNoPlainKeysOrValues() {
        DefaultSecureStorage(context).secureSave("access-xyz-secret", "user_access_token")

        val file = File(context.dataDir, "shared_prefs/${DefaultSecureStorage.PREFS_NAME}.xml")
        val deadline = System.currentTimeMillis() + 5_000
        var raw = ""
        while (System.currentTimeMillis() < deadline) {
            raw = if (file.exists()) file.readText() else ""
            if (raw.contains("<string name=") && raw.contains("</map>")) break
            Thread.sleep(50)
        }
        assertTrue(raw.contains("<string name="))
        assertFalse(raw.contains("access-xyz-secret"))
        assertFalse(raw.contains("user_access_token"))
    }

    @Test
    fun legacyEncryptedPrefsFileIsDeleted() {
        context.getSharedPreferences(DefaultSecureStorage.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("old", "value").commit()
        val legacy = File(context.dataDir, "shared_prefs/${DefaultSecureStorage.LEGACY_PREFS_NAME}.xml")
        assertTrue(legacy.exists())

        DefaultSecureStorage(context)

        assertFalse(legacy.exists())
    }

    @Test
    fun sessionSavedTogetherSurvivesANewInstance() {
        val auth = Auth.Authenticated(
            user = Customer(id = "user-123", email = "a@example.com", firstName = "Ann"),
            expires = LocalDateTime.of(2030, 1, 1, 0, 0),
            accessToken = "access-xyz",
            refreshToken = "refresh-abc",
        )

        DefaultSessionManager(DefaultSecureStorage(context)).save(auth)

        val restored = DefaultSessionManager(DefaultSecureStorage(context)).getAuthState() as Auth.Authenticated
        assertEquals("user-123", restored.user.id)
        assertEquals("a@example.com", restored.user.email)
        assertEquals("Ann", restored.user.firstName)
        assertEquals("access-xyz", restored.accessToken)
        assertEquals("refresh-abc", restored.refreshToken)
        assertEquals(auth.expires, restored.expires)
    }

    @Test
    fun secureSaveAllWritesEveryValueInTheSameFormatAsSecureSave() {
        val storage = DefaultSecureStorage(context)

        val saved = storage.secureSaveAll(mapOf("first" to "one", "second" to "two", "empty" to ""))

        assertTrue(saved)
        assertEquals("one", storage.secureLoad("first", "fallback"))
        assertEquals("two", DefaultSecureStorage(context).secureLoad("second", "fallback"))
        assertEquals("", storage.secureLoad("empty", "fallback"))
        storage.secureSave("three", "first")
        assertEquals("three", storage.secureLoad("first", "fallback"))
    }

    @Test
    fun aNewSessionReplacesEveryValueOfTheOldOne() {
        val storage = DefaultSecureStorage(context)
        val session = DefaultSessionManager(storage)
        val first = Auth.Authenticated(
            user = Customer(id = "user-a", email = "a@example.com", preferredCurrency = "ZAR"),
            expires = LocalDateTime.of(2030, 1, 1, 0, 0),
            accessToken = "access-a",
            refreshToken = "refresh-a",
        )
        session.save(first)

        session.save(first.copy(user = Customer(id = "user-b", email = "b@example.com"), accessToken = "access-b"))

        val restored = DefaultSessionManager(DefaultSecureStorage(context)).getAuthState() as Auth.Authenticated
        assertEquals("user-b", restored.user.id)
        assertEquals("b@example.com", restored.user.email)
        assertEquals(null, restored.user.preferredCurrency)
        assertEquals("access-b", restored.accessToken)
        assertEquals("refresh-a", restored.refreshToken)
    }

    @Test
    fun aValueMovedToAnotherKeyIsRemovedAndTheRestStay() {
        val storage = DefaultSecureStorage(context)
        storage.secureSaveAll(mapOf("first" to "one", "second" to "two"))
        val prefs = context.getSharedPreferences(DefaultSecureStorage.PREFS_NAME, Context.MODE_PRIVATE)
        val (overwritten, source) = prefs.all.keys.toList()
        prefs.edit().putString(overwritten, prefs.getString(source, null)).commit()

        val values = listOf(storage.secureLoad("first", "gone"), storage.secureLoad("second", "gone"))

        assertEquals(1, values.count { it == "gone" })
        assertEquals(1, values.count { it == "one" || it == "two" })
        assertFalse(prefs.contains(overwritten))
        assertEquals(1, prefs.all.size)
    }

    @Test
    fun aValueThatIsNotBase64IsRemoved() {
        val storage = DefaultSecureStorage(context)
        storage.secureSave("access-xyz", "token")
        val prefs = context.getSharedPreferences(DefaultSecureStorage.PREFS_NAME, Context.MODE_PRIVATE)
        val storedKey = prefs.all.keys.single()
        prefs.edit().putString(storedKey, "not base64 !!").commit()

        assertEquals("fallback", storage.secureLoad("token", "fallback"))
        assertFalse(prefs.contains(storedKey))
    }

    @Test
    fun readingAndRewritingTheSameKeyKeepsUsingTheSameEntry() {
        val storage = DefaultSecureStorage(context)
        storage.secureSave("one", "token")
        assertEquals("one", storage.secureLoad("token", ""))
        assertEquals("one", storage.secureLoad("token", ""))

        storage.secureSave("two", "token")

        assertEquals("two", storage.secureLoad("token", ""))
        assertEquals("two", DefaultSecureStorage(context).secureLoad("token", ""))
        val prefs = context.getSharedPreferences(DefaultSecureStorage.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(1, prefs.all.size)
    }

    @Test
    fun clearRemovesEverything() {
        val storage = DefaultSecureStorage(context)
        storage.secureSave("access-xyz", "token")
        storage.save(true, "flag")

        storage.clearSecureStorage()

        assertEquals("", storage.secureLoad("token", ""))
        assertEquals(false, storage.load<Boolean>("flag", false))
        assertEquals("", DefaultSecureStorage(context).secureLoad("token", ""))
    }
}
