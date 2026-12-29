package com.aiguitarcoach.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Sikker lokal opbevaring af API-nøgler: AES-256-GCM med nøgle i AndroidKeystore.
 * Kun IV + ciphertext gemmes i appens prefs (krypteret fil) — den rigtige nøgle
 * forlader aldrig Keystore-hærdet lagring, og der hardcodes ingen nøgler i koden.
 *
 * Hvis Keystore ikke er tilgængelig (fx visse emulatorer), fejler lagring/læsning
 * blidt (returnerer false/null) i stedet for at gemme nøgler i klartekst.
 */
class ApiKeyStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasKey(providerId: String): Boolean = prefs.contains(providerId)

    /** Gem nøgle krypteret. Tom streng fjerner nøglen. Returnerer true ved succes. */
    fun saveKey(providerId: String, plainKey: String): Boolean {
        val trimmed = plainKey.trim()
        if (trimmed.isEmpty()) {
            removeKey(providerId)
            return true
        }
        val key = getOrCreateKey() ?: return false
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            prefs.edit().putString(providerId, stored).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun loadKey(providerId: String): String? {
        val stored = prefs.getString(providerId, null) ?: return null
        val key = getOrCreateKey() ?: return null
        return try {
            val parts = stored.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun removeKey(providerId: String) {
        prefs.edit().remove(providerId).apply()
    }

    private fun getOrCreateKey(): SecretKey? = try {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null)
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            existing.secretKey
        } else {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val PREFS_NAME = "cloud_keys_enc"
        const val KEY_ALIAS = "guitarcoach_cloud_key_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
