package com.aiguitarcoach.ai

/**
 * Foruddefinerede OpenAI-kompatible cloud-providere (chat/completions-API).
 * Base-URL/model er startværdier — brugeren kan altid redigere dem i
 * Indstillinger, så presets aldrig låser brugeren til specifikke modelnavne.
 */
enum class CloudProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val needsAccountId: Boolean = false
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-3.5-flash-lite"
    ),
    CLOUDFLARE(
        id = "cloudflare",
        displayName = "Cloudflare Workers AI",
        defaultBaseUrl = "https://api.cloudflare.com/client/v4/accounts/{ACCOUNT_ID}/ai/v1",
        defaultModel = "@cf/meta/llama-3.1-8b-instruct-fp8-fast",
        needsAccountId = true
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "openai/gpt-oss-20b"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "meta-llama/llama-3.3-70b-instruct:free"
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        defaultModel = "deepseek-flash"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Brugerdefineret",
        defaultBaseUrl = "",
        defaultModel = ""
    );

    /** Fuldt chat/completions-endpoint efter trimning af base-URL. */
    fun chatUrl(resolvedBaseUrl: String): String =
        resolvedBaseUrl.trim().trimEnd('/') + "/chat/completions"

    companion object {
        fun byId(id: String?): CloudProviderPreset =
            entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

/** Udfasede Gemini-model-id'er der migreres til den aktuelle standardmodel. */
private val DEPRECATED_GEMINI_MODELS = setOf("gemini-3.5-flash")

/**
 * Effektiv konfiguration med sikre standardværdier og migrering:
 * - tom/blank model eller baseUrl → preset-defaults (fx Gemini:
 *   gemini-3.5-flash-lite + https://generativelanguage.googleapis.com/v1beta/openai)
 * - Gemins udfasede "gemini-3.5-flash" → "gemini-3.5-flash-lite"
 * - Bevidst valgte andre værdier (fx "gemini-3.6-flash" eller anden provider) bevares altid.
 */
fun effectiveConfig(preset: CloudProviderPreset, stored: ProviderUiConfig): ProviderUiConfig {
    val storedModel = stored.model.trim()
    val model = when {
        storedModel.isEmpty() -> preset.defaultModel
        preset == CloudProviderPreset.GEMINI && storedModel in DEPRECATED_GEMINI_MODELS ->
            CloudProviderPreset.GEMINI.defaultModel
        else -> storedModel
    }
    val baseUrl = stored.baseUrl.trim().ifBlank { preset.defaultBaseUrl }
    return stored.copy(model = model, baseUrl = baseUrl)
}

/** Brugerredigeret konfiguration pr. provider (uden API-nøgle — den ligger krypteret separat). */
data class ProviderUiConfig(
    val model: String = "",
    val baseUrl: String = "",
    val accountId: String = ""
)

/** Færdig provider klar til HTTP-kald (nøgle hentet fra ApiKeyStore ved kald-tidspunktet). */
data class ResolvedProvider(
    val preset: CloudProviderPreset,
    val apiKey: String,
    val model: String,
    val baseUrl: String
) {
    val providerId: String get() = preset.id
    val label: String get() = "${preset.displayName} · $model"
}

/**
 * Opløs en provider til kald-klar form, eller null hvis den ikke kan bruges
 * (manglende nøgle, manglende Account ID til Cloudflare, eller tom model/base-URL).
 */
fun resolveProvider(
    preset: CloudProviderPreset,
    config: ProviderUiConfig,
    apiKey: String?
): ResolvedProvider? {
    val key = apiKey?.trim().orEmpty()
    if (key.isEmpty()) return null
    val effective = effectiveConfig(preset, config)
    val model = effective.model
    if (model.isEmpty()) return null
    var baseUrl = effective.baseUrl
    if (baseUrl.isEmpty()) return null
    if (preset.needsAccountId) {
        val account = config.accountId.trim()
        if (account.isEmpty()) return null
        baseUrl = baseUrl.replace("{ACCOUNT_ID}", account)
    }
    return ResolvedProvider(preset = preset, apiKey = key, model = model, baseUrl = baseUrl)
}
