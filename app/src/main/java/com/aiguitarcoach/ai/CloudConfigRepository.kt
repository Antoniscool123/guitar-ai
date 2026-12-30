package com.aiguitarcoach.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.cloudDataStore: DataStore<Preferences> by preferencesDataStore(name = "cloud_ai")

/** Dagligt forbrug pr. provider (nulstilles ved døgnets skift). */
data class ProviderUsage(
    val calls: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val date: String = ""
) {
    /** Nulstil tællerne hvis gemt dato ikke er i dag. */
    fun forDate(today: String): ProviderUsage =
        if (date == today) this else ProviderUsage(date = today)

    fun serialize(): String = "$date|$calls|$inputTokens|$outputTokens"

    companion object {
        fun parse(stored: String?): ProviderUsage {
            if (stored.isNullOrBlank()) return ProviderUsage()
            val parts = stored.split("|")
            if (parts.size != 4) return ProviderUsage()
            return ProviderUsage(
                calls = parts[1].toIntOrNull() ?: 0,
                inputTokens = parts[2].toIntOrNull() ?: 0,
                outputTokens = parts[3].toIntOrNull() ?: 0,
                date = parts[0]
            )
        }
    }
}

/** Komplet cloud-konfiguration til UI/motor (nøgler indgår kun som ja/nej). */
data class CloudConfigData(
    val primaryProviderId: String = CloudProviderPreset.GEMINI.id,
    val fallbackEnabled: Boolean = true,
    // Frisk installation: alle presets starter med deres effektive standard-
    // konfiguration (Gemini = gemini-3.5-flash-lite + officiel base-URL).
    val configs: Map<String, ProviderUiConfig> = CloudProviderPreset.entries.associate { preset ->
        preset.id to effectiveConfig(preset, ProviderUiConfig())
    },
    val hasKeys: Set<String> = emptySet(),
    val usage: Map<String, ProviderUsage> = emptyMap()
)

/**
 * Persisterer cloud-indstillinger (uden hemmeligheder) i DataStore og dagligt
 * forbrug pr. provider. API-nøgler håndteres separat af [ApiKeyStore].
 */
class CloudConfigRepository(
    context: Context,
    private val apiKeyStore: ApiKeyStore
) {
    private val appContext = context.applicationContext
    private val store = appContext.cloudDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(CloudConfigData())
    val state: StateFlow<CloudConfigData> = _state.asStateFlow()

    init {
        scope.launch {
            store.data.collect { prefs ->
                val today = today()
                val configs = CloudProviderPreset.entries.associate { preset ->
                    // Effektive værdier: tomme felter fyldes med preset-defaults,
                    // og udfasede Gemini-modeller migreres (UI/motor ser altid
                    // den aktive standardmodel, fx gemini-3.5-flash-lite).
                    preset.id to effectiveConfig(
                        preset,
                        ProviderUiConfig(
                            model = prefs[modelKey(preset.id)] ?: "",
                            baseUrl = prefs[baseUrlKey(preset.id)] ?: "",
                            accountId = prefs[accountKey(preset.id)] ?: ""
                        )
                    )
                }
                val hasKeys = CloudProviderPreset.entries
                    .filter { apiKeyStore.hasKey(it.id) }
                    .map { it.id }
                    .toSet()
                val usage = CloudProviderPreset.entries.associate { preset ->
                    preset.id to ProviderUsage.parse(prefs[usageKey(preset.id)]).forDate(today)
                }
                _state.update {
                    CloudConfigData(
                        primaryProviderId = prefs[K.primary] ?: CloudProviderPreset.GEMINI.id,
                        fallbackEnabled = prefs[K.fallback] ?: true,
                        configs = configs,
                        hasKeys = hasKeys,
                        usage = usage
                    )
                }
            }
        }
    }

    suspend fun setPrimaryProvider(providerId: String) {
        store.edit { it[K.primary] = providerId }
    }

    suspend fun setFallbackEnabled(enabled: Boolean) {
        store.edit { it[K.fallback] = enabled }
    }

    suspend fun setProviderConfig(providerId: String, config: ProviderUiConfig) {
        store.edit { prefs ->
            prefs[modelKey(providerId)] = config.model
            prefs[baseUrlKey(providerId)] = config.baseUrl
            prefs[accountKey(providerId)] = config.accountId
        }
    }

    /**
     * Gem/fjern nøgle (krypteret via ApiKeyStore) og opdatér ja/nej-listen
     * udelukkende ud fra det faktiske resultat — aldrig ved blind optimisme.
     * Returnerer ApiKeyStore.SaveResult, så UI'et kan vise ægte fejl.
     */
    fun saveApiKey(providerId: String, plainKey: String): ApiKeyStore.SaveResult {
        val result = apiKeyStore.saveKey(providerId, plainKey)
        when (result) {
            is ApiKeyStore.SaveResult.Success ->
                _state.update { it.copy(hasKeys = it.hasKeys + providerId) }
            ApiKeyStore.SaveResult.Removed ->
                _state.update { it.copy(hasKeys = it.hasKeys - providerId) }
            is ApiKeyStore.SaveResult.Failure -> Unit // ingen state-ændring: nøglen ER ikke gemt
        }
        return result
    }

    /** True hvis der ligger en (muligvis ulæselig) nøglepost for provideren. */
    fun hasKeyEntry(providerId: String): Boolean = apiKeyStore.hasKey(providerId)

    /** Maskeret preview af gemt nøgle til UI ("AIza…wxyz"), eller null hvis ingen/læselig nøgle. */
    fun maskedKeyPreview(providerId: String): String? =
        apiKeyFor(providerId)?.let { maskApiKey(it) }

    fun removeApiKey(providerId: String) {
        apiKeyStore.removeKey(providerId)
        _state.update { it.copy(hasKeys = it.hasKeys - providerId) }
    }

    fun apiKeyFor(providerId: String): String? = apiKeyStore.loadKey(providerId)

    // ---------- Forbrug (fire-and-forget på IO-scope; flowet opdateres automatisk) ----------

    fun recordCall(providerId: String) {
        scope.launch {
            store.edit { prefs ->
                val current = ProviderUsage.parse(prefs[usageKey(providerId)]).forDate(today())
                prefs[usageKey(providerId)] = current.copy(calls = current.calls + 1).serialize()
            }
        }
    }

    fun recordTokens(providerId: String, inputTokens: Int, outputTokens: Int) {
        if (inputTokens <= 0 && outputTokens <= 0) return
        scope.launch {
            store.edit { prefs ->
                val current = ProviderUsage.parse(prefs[usageKey(providerId)]).forDate(today())
                prefs[usageKey(providerId)] = current.copy(
                    inputTokens = current.inputTokens + inputTokens,
                    outputTokens = current.outputTokens + outputTokens
                ).serialize()
            }
        }
    }

    fun resetUsage() {
        scope.launch {
            store.edit { prefs ->
                CloudProviderPreset.entries.forEach { prefs.remove(usageKey(it.id)) }
            }
        }
    }

    private object K {
        val primary = stringPreferencesKey("primary_provider")
        val fallback = booleanPreferencesKey("fallback_enabled")
    }

    private fun modelKey(providerId: String) = stringPreferencesKey("model_$providerId")
    private fun baseUrlKey(providerId: String) = stringPreferencesKey("baseurl_$providerId")
    private fun accountKey(providerId: String) = stringPreferencesKey("account_$providerId")
    private fun usageKey(providerId: String) = stringPreferencesKey("usage_$providerId")

    companion object {
        fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        /** Grov token-estimering (~4 tegn/token for dansk/engelsk tekst). */
        fun estimateTokens(text: String): Int =
            if (text.isEmpty()) 0 else maxOf(1, (text.length + 3) / 4)
    }
}
