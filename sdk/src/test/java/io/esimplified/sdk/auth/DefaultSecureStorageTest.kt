package io.esimplified.sdk.auth

import io.esimplified.sdk.model.Customer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.ProviderException
import java.time.LocalDateTime
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec

class DefaultSecureStorageTest {

    private class MemoryKeyValues : StorageKeyValues {
        val entries = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = entries[key]
        override fun putString(key: String, value: String) { entries[key] = value }
        override fun putStrings(entries: Map<String, String>) { this.entries.putAll(entries) }
        override fun remove(key: String) { entries.remove(key) }
        override fun clear() = entries.clear()
    }

    private class SoftwareCrypto : StorageCrypto {
        private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val hmac = KeyGenerator.getInstance("HmacSHA256").generateKey()

        var hashCalls = 0
        var decryptCalls = 0
        var decryptFailure: Exception? = null
        var encryptsBeforeFailure: Int? = null
        var failingHashCall: Int? = null
        var failingDecryptCall: Int? = null

        override fun hashKey(key: String): String {
            hashCalls++
            if (hashCalls == failingHashCall) throw ProviderException("Keystore busy")
            val mac = Mac.getInstance("HmacSHA256").apply { init(hmac) }
            return Base64.getUrlEncoder().encodeToString(mac.doFinal(key.toByteArray()))
        }

        override fun encrypt(plain: ByteArray, associatedData: ByteArray): ByteArray {
            encryptsBeforeFailure?.let { remaining ->
                if (remaining == 0) throw ProviderException("Keystore unavailable")
                encryptsBeforeFailure = remaining - 1
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes) }
            cipher.updateAAD(associatedData)
            return cipher.iv + cipher.doFinal(plain)
        }

        override fun decrypt(sealed: ByteArray, associatedData: ByteArray): ByteArray {
            decryptCalls++
            decryptFailure?.let { throw it }
            if (decryptCalls == failingDecryptCall) throw ProviderException("Keystore busy")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, sealed, 0, 12))
            cipher.updateAAD(associatedData)
            return cipher.doFinal(sealed, 12, sealed.size - 12)
        }
    }

    private val values = MemoryKeyValues()
    private val crypto = SoftwareCrypto()
    private val storage = DefaultSecureStorage(values, crypto)

    @Test
    fun `every supported type reads back as saved`() {
        storage.secureSave("access-token", "access")
        storage.save("text", "string")
        storage.save(true, "flag")
        storage.save(42, "int")
        storage.save(42L, "long")
        storage.save(1.5f, "float")

        assertEquals("access-token", storage.secureLoad("access", ""))
        assertEquals("text", storage.load("string", ""))
        assertEquals(true, storage.load("flag", false))
        assertEquals(42, storage.load<Int>("int", 0))
        assertEquals(42L, storage.load<Long>("long", 0L))
        assertEquals(1.5f, storage.load<Float>("float", 0f))
    }

    @Test
    fun `neither key names nor values are stored in plain text`() {
        storage.secureSave("access-token-value", "access_token")

        val stored = values.entries.entries.single()
        assertFalse(stored.key.contains("access_token"))
        assertFalse(stored.value.contains("access-token-value"))
    }

    @Test
    fun `a missing key returns the default`() {
        assertEquals("fallback", storage.secureLoad("absent", "fallback"))
        assertEquals(7, storage.load<Int>("absent", 7))
    }

    @Test
    fun `a value read as the wrong type returns the default`() {
        storage.save(true, "flag")

        assertEquals(3, storage.load<Int>("flag", 3))
    }

    @Test
    fun `a value moved to another key fails to decrypt and is removed`() {
        storage.secureSave("first", "a")
        storage.secureSave("second", "b")
        val keys = values.entries.keys.toList()
        values.entries[keys[1]] = values.entries.getValue(keys[0])

        assertEquals("", storage.secureLoad("b", ""))
        assertNull(values.entries[keys[1]])
        assertEquals("first", storage.secureLoad("a", ""))
    }

    @Test
    fun `a corrupted value is removed and the default returned`() {
        storage.secureSave("token", "access")
        val key = values.entries.keys.single()
        values.entries[key] = "not base64 !!"

        assertEquals("", storage.secureLoad("access", ""))
        assertTrue(values.entries.isEmpty())
    }

    @Test
    fun `a Keystore failure on read returns the default and keeps the value`() {
        storage.secureSave("token", "access")

        crypto.decryptFailure = ProviderException("Keystore busy")
        val duringFailure = storage.secureLoad("access", "fallback")
        crypto.decryptFailure = null

        assertEquals("fallback", duringFailure)
        assertEquals("token", storage.secureLoad("access", ""))
    }

    @Test
    fun `a wrapped Keystore failure on read keeps the value`() {
        storage.secureSave("token", "access")

        crypto.decryptFailure = IllegalBlockSizeException("Keystore operation failed")
        storage.secureLoad("access", "")
        crypto.decryptFailure = null

        assertEquals("token", storage.secureLoad("access", ""))
    }

    @Test
    fun `a key name is hashed once however often it is read or written`() {
        storage.secureSave("token", "access")
        storage.secureLoad("access", "")
        storage.secureLoad("access", "")
        storage.secureSave("other", "access")

        assertEquals(1, crypto.hashCalls)
        assertEquals("other", storage.secureLoad("access", ""))
    }

    @Test
    fun `a session save that cannot encrypt every value keeps the previous complete session`() {
        val session = DefaultSessionManager(storage)
        session.save(session("user-a", "access-a", "refresh-a"))

        crypto.encryptsBeforeFailure = 5
        session.save(session("user-b", "access-b", "refresh-b"))
        crypto.encryptsBeforeFailure = null

        val restored = DefaultSessionManager(storage).getAuthState() as Auth.Authenticated
        assertEquals("user-a", restored.user.id)
        assertEquals("a@example.com", restored.user.email)
        assertEquals("access-a", restored.accessToken)
        assertEquals("refresh-a", restored.refreshToken)
    }

    @Test
    fun `a session save writes every value and restores in a new session manager`() {
        DefaultSessionManager(storage).save(session("user-a", "access-a", "refresh-a"))

        val restored = DefaultSessionManager(storage).getAuthState() as Auth.Authenticated

        assertEquals("user-a", restored.user.id)
        assertEquals("access-a", restored.accessToken)
        assertEquals("refresh-a", restored.refreshToken)
        assertEquals(14, values.entries.size)
    }

    @Test
    fun `a Keystore failure on one value while restoring signs out for this launch and keeps the stored session`() {
        DefaultSessionManager(storage).save(session("user-a", "access-a", "refresh-a"))
        val stored = values.entries.toMap()

        crypto.failingDecryptCall = crypto.decryptCalls + 2
        val duringFailure = DefaultSessionManager(storage).getAuthState()
        crypto.failingDecryptCall = null

        assertEquals("signed out", described(duringFailure))
        assertEquals(stored, values.entries)
        val nextLaunch = DefaultSessionManager(storage).getAuthState() as Auth.Authenticated
        assertEquals("user-a", nextLaunch.user.id)
        assertEquals("access-a", nextLaunch.accessToken)
        assertEquals("refresh-a", nextLaunch.refreshToken)
    }

    @Test
    fun `a Keystore failure on one key name while restoring signs out for this launch and keeps the stored session`() {
        DefaultSessionManager(storage).save(session("user-a", "access-a", "refresh-a"))
        val stored = values.entries.toMap()

        crypto.failingHashCall = crypto.hashCalls + 2
        val duringFailure = DefaultSessionManager(DefaultSecureStorage(values, crypto)).getAuthState()
        crypto.failingHashCall = null

        assertEquals("signed out", described(duringFailure))
        assertEquals(stored, values.entries)
        val nextLaunch = DefaultSessionManager(DefaultSecureStorage(values, crypto)).getAuthState() as Auth.Authenticated
        assertEquals("refresh-a", nextLaunch.refreshToken)
    }

    @Test
    fun `a value the Keystore cannot authenticate is still removed while restoring`() {
        DefaultSessionManager(storage).save(session("user-a", "access-a", "refresh-a"))
        val keys = values.entries.keys.toList()
        values.entries[keys[0]] = values.entries.getValue(keys[1])

        DefaultSessionManager(storage)

        assertNull(values.entries[keys[0]])
        assertEquals(13, values.entries.size)
    }

    private fun described(auth: Auth): String = when (auth) {
        is Auth.Authenticated -> "signed in as ${auth.user.id} with refresh token '${auth.refreshToken}'"
        Auth.Unauthenticated -> "signed out"
    }

    private fun session(userId: String, accessToken: String, refreshToken: String) = Auth.Authenticated(
        user = Customer(id = userId, email = "${userId.removePrefix("user-")}@example.com"),
        expires = LocalDateTime.of(2030, 1, 1, 0, 0),
        accessToken = accessToken,
        refreshToken = refreshToken,
    )

    @Test
    fun `clearing removes everything`() {
        storage.secureSave("token", "access")
        storage.save(true, "flag")

        storage.clearSecureStorage()

        assertTrue(values.entries.isEmpty())
    }
}
