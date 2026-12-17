package io.esimplified.sdk.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.esimplified.sdk.SdkLog
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface StorageKeyValues {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun putStrings(entries: Map<String, String>)
    fun remove(key: String)
    fun clear()
}

internal interface StorageCrypto {
    fun hashKey(key: String): String
    fun encrypt(plain: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(sealed: ByteArray, associatedData: ByteArray): ByteArray
}

internal interface AllOrNothingSecureStorage {
    fun secureSaveAll(entries: Map<String, String>): Boolean
}

internal interface FaultReportingSecureStorage {
    fun secureLoadOrThrow(key: String, default: String): String
}

internal class DefaultSecureStorage internal constructor(
    private val values: StorageKeyValues,
    private val crypto: StorageCrypto,
) : SecureStorageProvider, AllOrNothingSecureStorage, FaultReportingSecureStorage {

    private val storedKeys = ConcurrentHashMap<String, String>()

    constructor(context: Context) : this(openStorage(context.applicationContext))

    private constructor(opened: Pair<StorageKeyValues, StorageCrypto>) : this(opened.first, opened.second)

    override fun secureLoad(key: String, default: String): String = read(key)?.let { decodeAs(it, default) } ?: default

    override fun secureLoadOrThrow(key: String, default: String): String =
        read(key, throwOnFault = true)?.let { decodeAs(it, default) } ?: default

    override fun secureSave(value: String, forKey: String) = write(forKey, encode(value))

    override fun secureSaveAll(entries: Map<String, String>): Boolean =
        try {
            values.putStrings(
                entries.entries.associate { (key, value) ->
                    val storedKey = storedKey(key)
                    storedKey to seal(storedKey, "s:$value")
                }
            )
            true
        } catch (e: Exception) {
            SdkLog.e("Failed to save ${entries.size} values together; nothing was written", e)
            false
        }

    override fun clearSecureStorage() {
        try {
            values.clear()
        } catch (e: Exception) {
            SdkLog.e("Failed to clear secure storage", e)
        }
    }

    override fun <T> load(key: String, default: T): T = read(key)?.let { decodeAs(it, default) } ?: default

    override fun <T> save(value: T, forKey: String) {
        val encoded = encode(value)
        if (encoded == null) {
            SdkLog.w("Unsupported type for save: ${value?.let { it::class.simpleName }}")
            return
        }
        write(forKey, encoded)
    }

    private fun read(key: String, throwOnFault: Boolean = false): String? {
        val storedKey = try {
            storedKey(key)
        } catch (e: Exception) {
            SdkLog.e("Failed to load key=$key", e)
            if (throwOnFault) throw e
            return null
        }
        val sealed = values.getString(storedKey) ?: return null
        return try {
            String(crypto.decrypt(Base64.getDecoder().decode(sealed), storedKey.toByteArray()), Charsets.UTF_8)
        } catch (e: Exception) {
            if (e is AEADBadTagException || e is IllegalArgumentException) {
                SdkLog.e("Stored value for key=$key is not readable; removing it", e)
                values.remove(storedKey)
            } else {
                SdkLog.e("Failed to decrypt key=$key; keeping it", e)
                if (throwOnFault) throw e
            }
            null
        }
    }

    private fun storedKey(key: String): String = storedKeys.getOrPut(key) { crypto.hashKey(key) }

    private fun seal(storedKey: String, encoded: String): String =
        Base64.getEncoder().encodeToString(crypto.encrypt(encoded.toByteArray(Charsets.UTF_8), storedKey.toByteArray()))

    private fun write(key: String, encoded: String?) {
        if (encoded == null) return
        try {
            val storedKey = storedKey(key)
            values.putString(storedKey, seal(storedKey, encoded))
        } catch (e: Exception) {
            SdkLog.e("Failed to save key=$key", e)
        }
    }

    private fun encode(value: Any?): String? = when (value) {
        is String -> "s:$value"
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        is Float -> "f:$value"
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> decodeAs(encoded: String, default: T): T? {
        val type = encoded.substringBefore(':', "")
        val raw = encoded.substringAfter(':', "")
        val decoded: Any? = when {
            type == "s" && (default is String || default == null) -> raw
            type == "b" && default is Boolean -> raw.toBooleanStrictOrNull()
            type == "i" && default is Int -> raw.toIntOrNull()
            type == "l" && default is Long -> raw.toLongOrNull()
            type == "f" && default is Float -> raw.toFloatOrNull()
            else -> null
        }
        return decoded as T?
    }

    internal companion object {
        const val PREFS_NAME = "esimplified_sdk_keystore_prefs"
        const val LEGACY_PREFS_NAME = "esimplified_sdk_secure_prefs"
        const val AES_KEY_ALIAS = "esimplified_sdk_storage_aes"
        const val HMAC_KEY_ALIAS = "esimplified_sdk_storage_hmac"

        private fun openStorage(context: Context): Pair<StorageKeyValues, StorageCrypto> {
            context.deleteSharedPreferences(LEGACY_PREFS_NAME)
            return try {
                open(context)
            } catch (firstAttemptFailure: Exception) {
                SdkLog.w("Keystore storage init failed; wiping and retrying once", firstAttemptFailure)
                wipe(context)
                try {
                    open(context)
                } catch (retryFailure: Exception) {
                    SdkLog.e("Keystore storage still failing after wipe; refusing to store tokens in plain text", retryFailure)
                    throw SecureStorageInitException(retryFailure)
                }
            }
        }

        private fun open(context: Context): Pair<StorageKeyValues, StorageCrypto> {
            val crypto = KeystoreCrypto()
            crypto.verify()
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return SharedPreferencesKeyValues(prefs) to crypto
        }

        private fun wipe(context: Context) {
            context.deleteSharedPreferences(PREFS_NAME)
            runCatching {
                KeyStore.getInstance(KeystoreCrypto.ANDROID_KEYSTORE).apply {
                    load(null)
                    deleteEntry(AES_KEY_ALIAS)
                    deleteEntry(HMAC_KEY_ALIAS)
                }
            }
        }
    }
}

internal class SharedPreferencesKeyValues(private val prefs: SharedPreferences) : StorageKeyValues {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    override fun putStrings(entries: Map<String, String>) {
        val editor = prefs.edit()
        entries.forEach { (key, value) -> editor.putString(key, value) }
        editor.apply()
    }
    override fun remove(key: String) = prefs.edit().remove(key).apply()
    override fun clear() = prefs.edit().clear().apply()
}

internal class KeystoreCrypto : StorageCrypto {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private val aesKey: SecretKey by lazy {
        existingKey(DefaultSecureStorage.AES_KEY_ALIAS) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                        DefaultSecureStorage.AES_KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }
            .generateKey()
    }

    private val hmacKey: SecretKey by lazy {
        existingKey(DefaultSecureStorage.HMAC_KEY_ALIAS) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
            .apply {
                init(KeyGenParameterSpec.Builder(DefaultSecureStorage.HMAC_KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build())
            }
            .generateKey()
    }

    fun verify() {
        val probe = "probe".toByteArray()
        check(decrypt(encrypt(probe, probe), probe).contentEquals(probe)) { "Keystore round trip failed" }
        hashKey("probe")
    }

    override fun hashKey(key: String): String {
        val mac = Mac.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
        mac.init(hmacKey)
        return Base64.getUrlEncoder().encodeToString(mac.doFinal(key.toByteArray(Charsets.UTF_8)))
    }

    override fun encrypt(plain: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, aesKey)
        cipher.updateAAD(associatedData)
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(sealed: ByteArray, associatedData: ByteArray): ByteArray {
        require(sealed.size > IV_LENGTH) { "Sealed value too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(TAG_BITS, sealed, 0, IV_LENGTH))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH)
    }

    private fun existingKey(alias: String): SecretKey? =
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_BITS = 128
    }
}

/**
 * Thrown by `EsimplifiedSdk.initialize` when the SDK cannot open its encrypted storage even after
 * a wipe and one retry. The SDK is not initialized and will NOT fall back to unencrypted storage.
 *
 * Catch it where `initialize` is called and call `initialize` again with your own
 * `storageProvider`. The stored session is gone, so the customer signs in again.
 */
class SecureStorageInitException(cause: Throwable) : Exception(
    "Encrypted storage could not be initialised. " +
        "The SDK refuses to fall back to plaintext storage and is not initialized. " +
        "Call initialize again with your own storageProvider.",
    cause,
)
