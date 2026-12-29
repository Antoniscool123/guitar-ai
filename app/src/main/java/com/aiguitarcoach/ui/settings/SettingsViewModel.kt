package com.aiguitarcoach.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.ai.DeviceInfo
import com.aiguitarcoach.ai.DownloadState
import com.aiguitarcoach.ai.ModelDownloadService
import com.aiguitarcoach.ai.ModelFileInfo
import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val deviceInfo: DeviceInfo? = null,
    val recommendedTier: String = "",
    val models: List<ModelFileInfo> = emptyList(),
    val loadedModelName: String? = null,
    val statusMessage: String? = null,
    val isWorking: Boolean = false,
    val downloadUrl: String = "",
    val downloadProgress: Float = 0f,
    val downloadBytes: Long = 0L,
    val downloadTotal: Long = 0L,
    val isDownloading: Boolean = false,
    val downloadError: String? = null,
    val downloadPaused: Boolean = false,
    val advancedExpanded: Boolean = false,
    val showUrlSection: Boolean = false,
    val levelDb: Double = -120.0
)

class SettingsViewModel(
    private val container: AppContainer,
    private val appContext: Context
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var meterJob: Job? = null

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            container.localLlmEngine.loadedModelName.collect { name ->
                _state.update { it.copy(loadedModelName = name) }
            }
        }
        viewModelScope.launch { DownloadState.progress.collect { _state.update { s -> s.copy(downloadProgress = it) } } }
        viewModelScope.launch { DownloadState.bytesDownloaded.collect { _state.update { s -> s.copy(downloadBytes = it) } } }
        viewModelScope.launch { DownloadState.totalBytes.collect { _state.update { s -> s.copy(downloadTotal = it) } } }
        viewModelScope.launch { DownloadState.isDownloading.collect { _state.update { s -> s.copy(isDownloading = it) } } }
        viewModelScope.launch {
            DownloadState.error.collect { err -> if (err != null) _state.update { it.copy(downloadError = err) } }
        }
        viewModelScope.launch {
            DownloadState.completedFile.collect { path ->
                if (path != null) {
                    onDownloadCompleted(path)
                }
            }
        }
        refreshDevice()
    }

    fun refreshDevice() {
        val info = container.modelManager.deviceInfo()
        val models = container.modelManager.listModels()
        _state.update {
            it.copy(
                deviceInfo = info,
                recommendedTier = container.modelManager.recommendedTier(),
                models = models
            )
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
    fun setCpuThreads(threads: Int) = updateSettings { it.copy(cpuThreads = threads) }
    fun setContextSize(size: Int) = updateSettings { it.copy(contextSize = size) }
    fun setTemperature(temp: Float) = updateSettings { it.copy(temperature = temp) }
    fun setMaxTokens(tokens: Int) = updateSettings { it.copy(maxTokens = tokens) }

    fun toggleAdvanced() = _state.update { it.copy(advancedExpanded = !it.advancedExpanded) }
    fun toggleUrlSection() = _state.update { it.copy(showUrlSection = !it.showUrlSection) }
    fun onDownloadUrlChange(url: String) = _state.update { it.copy(downloadUrl = url) }
    fun clearStatus() = _state.update { it.copy(statusMessage = null) }

    // ---------- Model ----------

    fun importGguf(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isWorking = true, statusMessage = "Importerer model…") }
            try {
                val info = withContext(Dispatchers.IO) {
                    val displayName = queryDisplayName(uri) ?: "model.gguf"
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Kunne ikke åbne filen")
                    container.modelManager.importFromStream(displayName, stream)
                }
                if (!info.isGguf) {
                    _state.update {
                        it.copy(isWorking = false, statusMessage = "Filen er ikke en gyldig .gguf-model (magic ugyldig).")
                    }
                    refreshDevice()
                    return@launch
                }
                updateSettings { it.copy(modelPath = info.path) }
                loadModel(info.path)
            } catch (e: Exception) {
                _state.update { it.copy(isWorking = false, statusMessage = "Import fejlede: ${e.message}") }
            }
        }
    }

    fun loadSelectedModel(path: String) {
        updateSettings { it.copy(modelPath = path) }
        loadModel(path)
    }

    private fun loadModel(path: String) {
        viewModelScope.launch {
            _state.update { it.copy(isWorking = true) }
            val settings = _state.value.settings
            container.localLlmEngine.loadModel(path, settings)
                .onSuccess {
                    _state.update {
                        it.copy(isWorking = false, statusMessage = "Model indlæst: ${File(path).name}")
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(isWorking = false, statusMessage = error.message ?: "Indlæsning fejlede")
                    }
                }
            refreshDevice()
        }
    }

    fun removeModel(path: String) {
        viewModelScope.launch {
            container.localLlmEngine.unloadModel()
            container.modelManager.deleteModel(path)
            updateSettings { it.copy(modelPath = null) }
            _state.update { it.copy(statusMessage = "Model fjernet.") }
            refreshDevice()
        }
    }

    // ---------- Download via URL ----------

    fun startDownload() {
        val url = _state.value.downloadUrl.trim()
        if (!url.startsWith("http")) {
            _state.update { it.copy(downloadError = "Indsæt en gyldig http(s)-URL til en .gguf-fil.") }
            return
        }
        DownloadState.reset()
        val name = url.substringAfterLast('/').substringBefore('?').ifBlank { "model.gguf" }
        _state.update { it.copy(downloadError = null, downloadPaused = false) }
        ModelDownloadService.start(appContext, url, name)
    }

    fun pauseDownload() {
        ModelDownloadService.pause(appContext)
        _state.update { it.copy(downloadPaused = true) }
    }

    fun resumeDownload() {
        val url = _state.value.downloadUrl.trim().ifBlank { DownloadState.currentUrl.orEmpty() }
        if (url.isBlank()) return
        ModelDownloadService.resume(appContext, url, url.substringAfterLast('/').ifBlank { "model.gguf" })
        _state.update { it.copy(downloadPaused = false) }
    }

    fun cancelDownload() {
        ModelDownloadService.cancel(appContext)
        DownloadState.reset()
        _state.update { it.copy(isDownloading = false, downloadProgress = 0f, downloadPaused = false) }
    }

    private fun onDownloadCompleted(path: String) {
        val file = File(path)
        if (!file.exists()) return
        val valid = container.modelManager.isValidGguf(file)
        _state.update {
            it.copy(
                statusMessage = if (valid) "Download færdig: ${file.name}. Tryk Indlæs model." else "Downloadet fil er ikke en gyldig .gguf.",
                isDownloading = false
            )
        }
        if (valid) {
            updateSettings { it.copy(modelPath = path) }
            loadModel(path)
        }
        refreshDevice()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
