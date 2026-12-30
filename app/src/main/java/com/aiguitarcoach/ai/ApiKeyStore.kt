package com.aiguitarcoach.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Normalisér en indtastet API-nøgle: fjern al whitespace (mellemrum,
 * linjeskift, faner) — nøgler indeholder aldrig whitespace, og copy/paste
 * fra fx mobilens browser tilføjer ofte trailing linjeskift.
 */
internal fun normalizeApiKey(raw: String): String = raw.replace(WHITESPACE_REGEX, "")

private val WHITESPACE_REGEX = Regex("\\s+")

/** Maskeret visning af en nøgle til UI, fx "AIza…wxyz" (længde ≤ 8 → kun prikker). */
internal fun maskApiKey(key: String): String {
    val normalized = normalizeApiKey(key)
    return if (normalized.length <= 8) "••••••••"
    else normalized.take(4) + "…" + normalized.takeLast(4)
}

/**
 * Fallback-kodning (kun når AndroidKeyStore er utilgængeligt på enheden,
 * fx visse emulatorer): XOR-obfuskeret Base64 i samme app-private
 * MODE_PRIVATE-prefs. Dette er IKKE stærk kryptering — det er en
 * sidste-udvej så nøgler stadig kan gemmes i appens private lager frem
 * for slet ikke, og det markeres tydeligt i UI'et ("reserve-lagring").
 * Den anbefalede vej er altid AES-GCM med Keystore-nøgle nedenfor.
 */
internal const val FALLBACK_PREFIX = "fb1:"

private val FALLBACK_XOR = intArrayOf(
    0x5A, 0x3C, 0x91, 0x27, 0xC4, 0x08, 0xF2, 0x6E,
    0xB5, 0x41, 0xDD, 0x73, 0x19, 0xA8, 0x54, 0xE0
)

internal fun fallbackEncode(key: String): String {
    val bytes = key.toByteArray(Charsets.UTF_8)
    val xored = ByteArray(bytes.size) { i ->
        (bytes[i].toInt() xor FALLBACK_XOR[i % FALLBACK_XOR.size]).toByte()
    }
    return FALLBACK_PREFIX + java.util.Base64.getEncoder().withoutPadding().encodeToString(xored)
}

internal fun fallbackDecode(stored: String): String? = try {
    val raw = java.util.Base64.getDecoder().decode(stored.removePrefix(FALLBACK_PREFIX))
    val plain = ByteArray(raw.size) { i ->
        (raw[i].toInt() xor FALLBACK_XOR[i % FALLBACK_XOR.size]).toByte()
    }
    String(plain, Charsets.UTF_8)
} catch (_: Exception) {
    null
}

/**
 * Sikker lokal opbevaring af API-nøgler: AES-256-GCM med nøgle i AndroidKeystore.
 * Kun IV + ciphertext gemmes i appens prefs (MODE_PRIVATE) — den rigtige nøgle
 * forlader aldrig Keystore-hærdet lagring, og der hardcodes ingen nøgler i koden.
 *
 * Omarbejdet efter en kritisk bug på rigtig telefon ("Gem" tømte feltet, "Test"
 * sagde "Ingen forbindelse"):
 * - Ingen fejl sluges lydløst: [saveKey] returnerer et eksplicit resultat, og
 *   gemning verificeres ved at læse tilbage og dekryptere (roundtrip).
 * - `.commit()` (synkron) bruges i stedet for `.apply()`, så en proces-død
 *   lige efter Gem ikke kan miste nøglen.
 * - [loadKey] opretter ALDRIG en ny Keystore-nøgle (det gjorde den gemte
 *   nøgle ulæselig efter keystore-nulstilling). Kun [saveKey] opretter nøgle.
 * - Invaliderede nøgler (fx efter ændret skærmlås) slettes og genskabes én gang.
 * - Er AndroidKeyStore utilgængeligt, bruges den dokumenterede fallback
 *   ([fallbackEncode]) i samme private prefs, og resultatet markerer det.
 */
class ApiKeyStore(context: Context) {

    /** Resultat af en gemning — så UI'et aldrig kan lade som om nøglen er gemt, når den ikke er. */
    sealed interface SaveResult {
        /** Nøglen er gemt og verificeret ved roundtrip. [viaFallback] = reserve-lagring (Keystore utilgængelig). */
        data class Success(val viaFallback: Boolean = false) : SaveResult

        /** Tom nøgle → eksisterende nøgle er fjernet. */
        data object Removed : SaveResult

        data class Failure(val kind: FailureKind) : SaveResult

        enum class FailureKind { KEYSTORE_ERROR, STORAGE_ERROR, VERIFY_FAILED }
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasKey(providerId: String): Boolean = prefs.contains(providerId)

    /**
     * Gem nøgle krypteret og verificér ved roundtrip. Tom/blank nøgle fjerner
     * den eksisterende nøgle og returnerer [SaveResult.Removed].
     */
    fun saveKey(providerId: String, plainKey: String): SaveResult {
        val trimmed = normalizeApiKey(plainKey)
        if (trimmed.isEmpty()) {
            removeKey(providerId)
            return SaveResult.Removed
        }
        // Primær vej: AES-GCM med Keystore-nøgle (gen-skab én gang ved invalidering).
        val keystoreKey = getOrCreateKey(createIfMissing = true)
        if (keystoreKey != null) {
            try {
                val stored = encryptWith(keystoreKey, trimmed)
                if (persistAndVerify(providerId, stored, trimmed)) {
                    return SaveResult.Success(viaFallback = false)
                }
            } catch (e: KeyPermanentlyInvalidatedException) {
                Log.w(TAG, "Keystore-nøgle invalideret ved kryptering — genskaber og prøver igen")
                deleteKeyEntry()
                val fresh = getOrCreateKey(createIfMissing = true)
                if (fresh != null) {
                    try {
                        val stored = encryptWith(fresh, trimmed)
                        if (persistAndVerify(providerId, stored, trimmed)) {
                            return SaveResult.Success(viaFallback = false)
                        }
                    } catch (retryError: Exception) {
                        Log.w(TAG, "Kryptering fejlede efter genskabelse: ${retryError.javaClass.simpleName}")
                    }
                }
            } catch (e: Exception) {
                // Log kun exception-TYPEN — aldrig nøglen eller dens indhold.
                Log.w(TAG, "Keystore-kryptering fejlede: ${e.javaClass.simpleName}")
            }
        } else {
            Log.w(TAG, "AndroidKeyStore utilgængelig — bruger reserve-lagring")
        }
        // Fallback (dokumenteret): nøglen gemmes obfuskeret i samme private prefs.
        val fallbackStored = fallbackEncode(trimmed)
        return if (persistAndVerify(providerId, fallbackStored, trimmed)) {
            SaveResult.Success(viaFallback = true)
        } else {
            SaveResult.Failure(SaveResult.FailureKind.STORAGE_ERROR)
        }
    }

    /** Indlæs og dekrypter nøgle. Opretter ALDRIG en ny Keystore-nøgle. */
    fun loadKey(providerId: String): String? {
        val stored = prefs.getString(providerId, null) ?: return null
        return decryptStored(stored)
    }

    fun removeKey(providerId: String) {
        prefs.edit().remove(providerId).commit()
    }

    /** Synkron skrivning (.commit) + roundtrip: læses tilbage og dekrypteres til sammenligning. */
    private fun persistAndVerify(providerId: String, stored: String, plainKey: String): Boolean {
        val committed = prefs.edit().putString(providerId, stored).commit()
        if (!committed) {
            Log.w(TAG, "SharedPreferences-commit fejlede")
            return false
        }
        val back = prefs.getString(providerId, null) ?: return false
        return decryptStored(back) == plainKey
    }

    private fun encryptWith(key: SecretKey, plainKey: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainKey.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    private fun decryptStored(stored: String): String? {
        if (stored.startsWith(FALLBACK_PREFIX)) return fallbackDecode(stored)
        // KUN eksisterende nøgle — opret aldrig ved læsning (det ville gøre
        // ældre ciphertext ulæselig og få gemte nøgler til at "forsvinde").
        val key = getOrCreateKey(createIfMissing = false) ?: return null
        return try {
            val parts = stored.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "Keystore-nøgle invalideret ved dekryptering — sletter den gamle post")
            deleteKeyEntry()
            null
        } catch (e: Exception) {
            Log.w(TAG, "Dekryptering fejlede: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun getOrCreateKey(createIfMissing: Boolean): SecretKey? = try {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null)
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        when {
            existing != null -> existing.secretKey
            !createIfMissing -> null
            else -> {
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
        }
    } catch (e: Exception) {
        Log.w(TAG, "Keystore-adgang fejlede: ${e.javaClass.simpleName}")
        null
    }

    private fun deleteKeyEntry() {
        try {
            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
            keyStore.load(null)
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
            Log.w(TAG, "Kunne ikke slette Keystore-post: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "ApiKeyStore"
        const val PREFS_NAME = "cloud_keys_enc"
        const val KEY_ALIAS = "guitarcoach_cloud_key_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
