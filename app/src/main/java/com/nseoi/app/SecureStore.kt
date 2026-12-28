package com.nseoi.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts small secrets (API keys, PIN data) with a key that lives inside the phone's Android Keystore.
 * The key cannot be copied out of the phone, so a stolen backup or copied file is unreadable.
 */
object SecureStore {
    private const val ALIAS = "nseoi_secret_key"
    private const val PROVIDER = "AndroidKeyStore"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER)
        ks.load(null)
        val existing = ks.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Returns text that is safe to store. Starts with "e:" when encrypted, "p:" if the phone could not encrypt. */
    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val iv = c.iv
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            "e:" + Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            "p:" + plain
        }
    }

    /** Reads a stored value. Older plain values (saved before encryption existed) are returned as they are. */
    fun decrypt(stored: String?): String {
        if (stored.isNullOrEmpty()) return ""
        return try {
            when {
                stored.startsWith("e:") -> {
                    val parts = stored.split(":")
                    val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                    val ct = Base64.decode(parts[2], Base64.NO_WRAP)
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
                    String(c.doFinal(ct), Charsets.UTF_8)
                }
                stored.startsWith("p:") -> stored.substring(2)
                else -> stored
            }
        } catch (e: Exception) {
            ""
        }
    }

    fun isEncrypted(stored: String?): Boolean = stored != null && stored.startsWith("e:")
}
