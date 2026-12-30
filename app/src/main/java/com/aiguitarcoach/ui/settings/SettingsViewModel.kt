package com.aiguitarcoach.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.R
import com.aiguitarcoach.ai.ApiKeyStore
import com.aiguitarcoach.ai.CloudProviderPreset
import com.aiguitarcoach.ai.CloudTestMessages
import com.aiguitarcoach.ai.effectiveConfig
import com.aiguitarcoach.ai.maskApiKey
import com.aiguitarcoach.ai.normalizeApiKey
import com.aiguitarcoach.ai.CloudTestResult
import com.aiguitarcoach.ai.ProviderUiConfig
import com.aiguitarcoach.ai.ProviderUsage
import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val advancedExpanded: Boolean = false,
    val levelDb: Double = -120.0,
    // Cloud-AI
    val cloudPrimaryId: String = CloudProviderPreset.GEMINI.id,
    val cloudFallbackEnabled: Boolean = true,
    val cloudConfigs: Map<String, ProviderUiConfig> = emptyMap(),
    val cloudHasKeys: Set<String> = emptySet(),
    val cloudUsage: Map<String, ProviderUsage> = emptyMap(),
    val cloudLabel: String? = null,
    val cloudReady: Boolean = false,
    val cloudApiKeyInput: String = "",
    val cloudSavedKeyMasked: String? = null,
    val cloudShowKey: Boolean = false,
    val cloudModelDraft: String = "",
    val cloudBaseUrlDraft: String = "",
    val cloudAccountDraft: String = "",
    val cloudTestRunning: Boolean = false,
    val cloudTestMessage: String? = null,
    val cloudTestOk: Boolean = false
)

class SettingsViewModel(
    private val container: AppContainer,
    private val appContext: Context
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var meterJob: Job? = null
    private var saveJob: Job? = null
    private var draftsLoadedFor: String? = null
    private var previewTagFor: String? = null

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            container.cloudConfigRepository.state.collect { cloud ->
                _state.update { current ->
                    val next = current.copy(
                        cloudPrimaryId = cloud.primaryProviderId,
                        cloudFallbackEnabled = cloud.fallbackEnabled,
                        cloudConfigs = cloud.configs,
                        cloudHasKeys = cloud.hasKeys,
                        cloudUsage = cloud.usage
                    )
                    // Udarbejdede tekstfelter genindlæses kun ved provider-skift,
                    // så igangværende indtastning ikke overskrives af flow-emissioner.
                    if (draftsLoadedFor != cloud.primaryProviderId) {
                        draftsLoadedFor = cloud.primaryProviderId
                        val cfg = cloud.configs[cloud.primaryProviderId] ?: ProviderUiConfig()
                        next.copy(
                            cloudModelDraft = cfg.model,
                            cloudBaseUrlDraft = cfg.baseUrl,
                            cloudAccountDraft = cfg.accountId,
                            cloudApiKeyInput = "",
                            cloudTestMessage = null,
                            cloudTestOk = false
                        )
                    } else {
                        next
                    }
                }
                // Maskeret preview ("AIza…wxyz") til gemt-badge — opdateres ved provider-/nøgleændring.
                val previewTag = cloud.primaryProviderId + "|" +
                    (cloud.primaryProviderId in cloud.hasKeys)
                if (previewTag != previewTagFor) {
                    previewTagFor = previewTag
                    val provider = cloud.primaryProviderId
                    viewModelScope.launch {
                        val masked = withContext(Dispatchers.IO) {
                            container.cloudConfigRepository.maskedKeyPreview(provider)
                        }
                        _state.update { current ->
                            if (current.cloudPrimaryId == provider) {
                                current.copy(cloudSavedKeyMasked = masked)
                            } else {
                                current
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            container.cloudLlmEngine.activeModelLabel.collect { label ->
                _state.update { it.copy(cloudLabel = label, cloudReady = label != null) }
            }
        }
    }

    fun startLevelMeter() {
        if (meterJob?.isActive == true) return
        container.audioCaptureEngine.start { }
        meterJob = viewModelScope.launch {
            container.audioCaptureEngine.levelDb.collect { db ->
                _state.update { it.copy(levelDb = db) }
            }
        }
    }

    fun stopLevelMeter() {
        meterJob?.cancel()
        meterJob = null
        container.audioCaptureEngine.stop()
    }

    override fun onCleared() {
        stopLevelMeter()
        super.onCleared()
    }

    // ---------- Indstillinger ----------

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { container.settingsRepository.update(transform) }
    }

    fun setThemeMode(mode: com.aiguitarcoach.ui.theme.ThemeMode) = updateSettings { it.copy(themeMode = mode) }
    fun setCoachLanguage(lang: com.aiguitarcoach.data.CoachLanguage) = updateSettings { it.copy(coachLanguage = lang) }
    fun setShowDebug(enabled: Boolean) = updateSettings { it.copy(showDebugStats = enabled) }
    fun setNoiseGate(db: Float) = updateSettings { it.copy(noiseGateDb = db) }
    fun setSensitivity(value: Float) = updateSettings { it.copy(inputSensitivity = value) }
    fun setLatency(ms: Int) = updateSettings { it.copy(latencyCalibrationMs = ms) }
    fun setHaptics(enabled: Boolean) = updateSettings { it.copy(hapticsEnabled = enabled) }
    fun setTemperature(temp: Float) = updateSettings { it.copy(temperature = temp) }
    fun setMaxTokens(tokens: Int) = updateSettings { it.copy(maxTokens = tokens) }

    fun toggleAdvanced() = _state.update { it.copy(advancedExpanded = !it.advancedExpanded) }

    // ---------- Cloud-AI ----------

    fun selectProvider(providerId: String) {
        if (providerId == _state.value.cloudPrimaryId) return
        viewModelScope.launch { container.cloudConfigRepository.setPrimaryProvider(providerId) }
    }

    fun setCloudFallback(enabled: Boolean) {
        viewModelScope.launch { container.cloudConfigRepository.setFallbackEnabled(enabled) }
    }

    fun onCloudApiKeyInputChange(value: String) = _state.update { it.copy(cloudApiKeyInput = value) }

    fun toggleCloudShowKey() = _state.update { it.copy(cloudShowKey = !it.cloudShowKey) }

    fun saveCloudApiKey() {
        val providerId = _state.value.cloudPrimaryId
        val key = normalizeApiKey(_state.value.cloudApiKeyInput)
        if (key.isEmpty()) {
            // Tomt felt: konkret fejl i stedet for tavs "sletning" eller generisk besked.
            _state.update {
                it.copy(
                    cloudTestMessage = appContext.getString(R.string.settings_cloud_no_key),
                    cloudTestOk = false
                )
            }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.cloudConfigRepository.saveApiKey(providerId, key)
            }
            when (result) {
                is ApiKeyStore.SaveResult.Success -> _state.update {
                    it.copy(
                        // Bevar nøglen i feltet (maskeret med vis/skjul) + klar "Gemt"-bekræftelse.
                        cloudApiKeyInput = key,
                        cloudSavedKeyMasked = maskApiKey(key),
                        cloudTestMessage = appContext.getString(
                            if (result.viaFallback) R.string.settings_cloud_saved_fallback
                            else R.string.settings_cloud_saved_ok
                        ),
                        cloudTestOk = true
                    )
                }
                ApiKeyStore.SaveResult.Removed -> _state.update {
                    it.copy(
                        cloudSavedKeyMasked = null,
                        cloudTestMessage = appContext.getString(R.string.settings_cloud_removed),
                        cloudTestOk = true
                    )
                }
                is ApiKeyStore.SaveResult.Failure -> _state.update {
                    // Bevar indtastningen og vis den konkrete årsag — lad aldrig som om nøglen er gemt.
                    it.copy(
                        cloudTestMessage = appContext.getString(
                            R.string.settings_cloud_save_fail,
                            saveFailureReason(result.kind)
                        ),
                        cloudTestOk = false
                    )
                }
            }
        }
    }

    private fun saveFailureReason(kind: ApiKeyStore.SaveResult.FailureKind): String =
        appContext.getString(
            when (kind) {
                ApiKeyStore.SaveResult.FailureKind.KEYSTORE_ERROR ->
                    R.string.settings_cloud_save_fail_crypto
                ApiKeyStore.SaveResult.FailureKind.STORAGE_ERROR,
                ApiKeyStore.SaveResult.FailureKind.VERIFY_FAILED ->
                    R.string.settings_cloud_save_fail_storage
            }
        )

    fun removeCloudApiKey() {
        val providerId = _state.value.cloudPrimaryId
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.cloudConfigRepository.removeApiKey(providerId) }
            _state.update {
                it.copy(
                    cloudApiKeyInput = "",
                    cloudSavedKeyMasked = null,
                    cloudTestMessage = appContext.getString(R.string.settings_cloud_removed),
                    cloudTestOk = true
                )
            }
        }
    }

    fun onCloudModelChange(value: String) {
        _state.update { it.copy(cloudModelDraft = value) }
        scheduleConfigSave()
    }

    fun onCloudBaseUrlChange(value: String) {
        _state.update { it.copy(cloudBaseUrlDraft = value) }
        scheduleConfigSave()
    }

    fun onCloudAccountChange(value: String) {
        _state.update { it.copy(cloudAccountDraft = value) }
        scheduleConfigSave()
    }

    private fun scheduleConfigSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600)
            val s = _state.value
            container.cloudConfigRepository.setProviderConfig(
                s.cloudPrimaryId,
                ProviderUiConfig(
                    model = s.cloudModelDraft,
                    baseUrl = s.cloudBaseUrlDraft,
                    accountId = s.cloudAccountDraft
                )
            )
        }
    }

    fun testCloudConnection() {
        if (_state.value.cloudTestRunning) return
        val snapshot = _state.value
        val providerId = snapshot.cloudPrimaryId
        val fieldKey = normalizeApiKey(snapshot.cloudApiKeyInput)
        val draftConfig = ProviderUiConfig(
            model = snapshot.cloudModelDraft,
            baseUrl = snapshot.cloudBaseUrlDraft,
            accountId = snapshot.cloudAccountDraft
        )
        _state.update { it.copy(cloudTestRunning = true, cloudTestMessage = null) }
        viewModelScope.launch {
            // 1) Gem aktuelle felter først — debounce-gemningen (600 ms) må
            //    ikke nå at forsinke testen med forældede værdier.
            container.cloudConfigRepository.setProviderConfig(providerId, draftConfig)
            // 2) Autogem nøglen fra feltet, så test og coach ser den med det samme.
            if (fieldKey.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    container.cloudConfigRepository.saveApiKey(providerId, fieldKey)
                }
            }
            val hasStored = withContext(Dispatchers.IO) {
                container.cloudConfigRepository.hasKeyEntry(providerId)
            }
            if (fieldKey.isEmpty() && !hasStored) {
                _state.update {
                    it.copy(
                        cloudTestRunning = false,
                        cloudTestMessage = CloudTestMessages.noKey(),
                        cloudTestOk = false
                    )
                }
                return@launch
            }
            // Maskeringsnøgle til fejltekster (fjernes fra teksterne — vises/logges aldrig).
            val maskingKey = fieldKey.ifEmpty {
                withContext(Dispatchers.IO) {
                    container.cloudConfigRepository.apiKeyFor(providerId)
                } ?: ""
            }
            val result = container.cloudLlmEngine.testConnection(
                providerId = providerId,
                apiKeyOverride = fieldKey.ifEmpty { null },
                configOverride = draftConfig
            )
            val preset = CloudProviderPreset.byId(providerId)
            val effective = effectiveConfig(preset, draftConfig)
            val chatUrl = preset.chatUrl(
                if (preset.needsAccountId) {
                    effective.baseUrl.replace("{ACCOUNT_ID}", draftConfig.accountId.trim())
                } else {
                    effective.baseUrl
                }
            )
            val (message, ok) = when (result) {
                is CloudTestResult.Ok ->
                    appContext.getString(R.string.settings_cloud_test_ok, result.elapsedMs.toString()) to true
                CloudTestResult.NotConfigured -> CloudTestMessages.noKey() to false
                CloudTestResult.KeyUnreadable -> CloudTestMessages.keyUnreadable() to false
                CloudTestResult.MissingAccountId -> CloudTestMessages.missingAccountId() to false
                CloudTestResult.MissingConfig -> CloudTestMessages.missingConfig() to false
                is CloudTestResult.HttpError -> CloudTestMessages.http(
                    code = result.code,
                    errorBody = result.errorBody,
                    retryAfterSec = result.retryAfterSec,
                    chatUrl = chatUrl,
                    model = effective.model,
                    apiKey = maskingKey
                ) to false
                is CloudTestResult.NetworkError ->
                    CloudTestMessages.network(result.errorType, result.message, maskingKey) to false
            }
            _state.update { it.copy(cloudTestRunning = false, cloudTestMessage = message, cloudTestOk = ok) }
        }
    }

    fun resetCloudUsage() {
        container.cloudConfigRepository.resetUsage()
    }
}
