package io.esimplified.sdk.auth

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.KeyStore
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
        while (!file.exists() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val raw = file.readText()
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
