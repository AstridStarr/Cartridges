// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.preferences

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts sensitive preference values (BYOK client secret and
 * OAuth bearer token) before persisting them in DataStore.
 */
interface SecretCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(stored: String): String?
}

/**
 * Pass-through cipher used by headless JVM unit tests where AndroidKeyStore is
 * unavailable.
 */
object NoOpSecretCipher : SecretCipher {
    override fun encrypt(plaintext: String): String = plaintext
    override fun decrypt(stored: String): String = stored
}

/**
 * Pure platform [SecretCipher] backed by AndroidKeyStore AES-256-GCM.
 *
 * Stored ciphertext uses the versioned format `enc:v1:<base64(iv || ciphertext+tag)>`.
 * Pre-existing unprefixed legacy plaintext values remain readable on upgrade
 * until re-saved, while corrupted or undecryptable ciphertext returns `null`.
 */
class AndroidKeyStoreSecretCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SecretCipher {

    @Volatile
    private var cachedKey: SecretKey? = null

    override fun encrypt(plaintext: String): String {
        return try {
            encryptWithKey(getOrCreateKey(), plaintext)
        } catch (e: GeneralSecurityException) {
            // Recover once if the keystore entry was invalidated.
            deleteKeyQuietly()
            try {
                encryptWithKey(getOrCreateKey(), plaintext)
            } catch (retryError: GeneralSecurityException) {
                throw IOException("Unable to encrypt stored secret", retryError)
            }
        }
    }

    override fun decrypt(stored: String): String? {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(PREFIX)) {
            // Backward compatibility for legacy unencrypted values on upgrade.
            return stored
        }
        val encoded = stored.substring(PREFIX.length)
        val combined = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (combined.size <= GCM_IV_BYTES) return null

        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        return try {
            val key = getExistingKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            cachedKey = null
            null
        }
    }

    private fun encryptWithKey(key: SecretKey, plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    @Synchronized
    private fun getExistingKey(): SecretKey? {
        cachedKey?.let { return it }
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        return (keyStore.getKey(keyAlias, null) as? SecretKey)?.also { cachedKey = it }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .build()
        generator.init(spec)
        return generator.generateKey().also { cachedKey = it }
    }

    @Synchronized
    private fun deleteKeyQuietly() {
        cachedKey = null
        runCatching {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    companion object {
        const val PREFIX = "enc:v1:"
        private const val DEFAULT_KEY_ALIAS = "cartridges_byok_secret_key"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BITS = 256
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}
