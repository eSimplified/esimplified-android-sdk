package io.esimplified.sdk.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec

class DefaultSecureStorageTest {

    private class MemoryKeyValues : StorageKeyValues {
        val entries = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = entries[key]
        override fun putString(key: String, value: String) { entries[key] = value }
        override fun remove(key: String) { entries.remove(key) }
        override fun clear() = entries.clear()
    }

    private class SoftwareCrypto : StorageCrypto {
        private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val hmac = KeyGenerator.getInstance("HmacSHA256").generateKey()

        override fun hashKey(key: String): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(hmac) }
            return Base64.getUrlEncoder().encodeToString(mac.doFinal(key.toByteArray()))
        }

        override fun encrypt(plain: ByteArray, associatedData: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes) }
            cipher.updateAAD(associatedData)
            return cipher.iv + cipher.doFinal(plain)
        }

        override fun decrypt(sealed: ByteArray, associatedData: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, sealed, 0, 12))
            cipher.updateAAD(associatedData)
            return cipher.doFinal(sealed, 12, sealed.size - 12)
        }
    }

    private val values = MemoryKeyValues()
    private val storage = DefaultSecureStorage(values, SoftwareCrypto())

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
    fun `clearing removes everything`() {
        storage.secureSave("token", "access")
        storage.save(true, "flag")

        storage.clearSecureStorage()

        assertTrue(values.entries.isEmpty())
    }
}
