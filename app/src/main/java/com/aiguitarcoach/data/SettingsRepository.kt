package com.aiguitarcoach.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aiguitarcoach.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "guitar_settings")

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val coachLanguage: CoachLanguage = CoachLanguage.DANSK,
    val showDebugStats: Boolean = false,
    val noiseGateDb: Float = -45f,
    val inputSensitivity: Float = 1.0f,
    val latencyCalibrationMs: Int = 0,
    val hapticsEnabled: Boolean = true,
    val cpuThreads: Int = 0, // 0 = Auto
    val contextSize: Int = 2048,
    val temperature: Float = 0.6f,
    val maxTokens: Int = 256,
    val modelPath: String? = null,
    val metronomeBpm: Int = 96,
    val tunerPreset: Tuning = Tuning.STANDARD,
    val referencePitchHz: Int = 440
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    val settingsFlow: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[K.themeMode] ?: ThemeMode.DARK.name)
            }.getOrDefault(ThemeMode.DARK),
            coachLanguage = runCatching {
                CoachLanguage.valueOf(prefs[K.coachLanguage] ?: CoachLanguage.DANSK.name)
            }.getOrDefault(CoachLanguage.DANSK),
            showDebugStats = prefs[K.showDebug] ?: false,
            noiseGateDb = prefs[K.noiseGate] ?: -45f,
            inputSensitivity = prefs[K.sensitivity] ?: 1.0f,
            latencyCalibrationMs = prefs[K.latency] ?: 0,
            hapticsEnabled = prefs[K.haptics] ?: true,
            cpuThreads = prefs[K.cpuThreads] ?: 0,
            contextSize = prefs[K.contextSize] ?: 2048,
            temperature = prefs[K.temperature] ?: 0.6f,
            maxTokens = prefs[K.maxTokens] ?: 256,
            modelPath = prefs[K.modelPath],
            metronomeBpm = prefs[K.metronomeBpm] ?: 96,
            tunerPreset = runCatching {
                Tuning.valueOf(prefs[K.tunerPreset] ?: Tuning.STANDARD.name)
            }.getOrDefault(Tuning.STANDARD),
            referencePitchHz = prefs[K.referencePitch] ?: 440
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            // Vi læser nuværende via en engangs-Flow-samling i kalderen; her anvender vi
            // den transformerede værdi ved at læse alle nøgler fra prefs direkte.
            val current = prefs.toSettings()
            val next = transform(current)
            prefs[K.themeMode] = next.themeMode.name
            prefs[K.coachLanguage] = next.coachLanguage.name
            prefs[K.showDebug] = next.showDebugStats
            prefs[K.noiseGate] = next.noiseGateDb
            prefs[K.sensitivity] = next.inputSensitivity
            prefs[K.latency] = next.latencyCalibrationMs
            prefs[K.haptics] = next.hapticsEnabled
            prefs[K.cpuThreads] = next.cpuThreads
            prefs[K.contextSize] = next.contextSize
            prefs[K.temperature] = next.temperature
            prefs[K.maxTokens] = next.maxTokens
            if (next.modelPath == null) prefs.remove(K.modelPath) else prefs[K.modelPath] = next.modelPath
            prefs[K.metronomeBpm] = next.metronomeBpm
            prefs[K.tunerPreset] = next.tunerPreset.name
            prefs[K.referencePitch] = next.referencePitchHz
        }
    }

    private fun Preferences.toSettings(): AppSettings = AppSettings(
        themeMode = runCatching { ThemeMode.valueOf(this[K.themeMode] ?: ThemeMode.DARK.name) }.getOrDefault(ThemeMode.DARK),
        coachLanguage = runCatching { CoachLanguage.valueOf(this[K.coachLanguage] ?: CoachLanguage.DANSK.name) }.getOrDefault(CoachLanguage.DANSK),
        showDebugStats = this[K.showDebug] ?: false,
        noiseGateDb = this[K.noiseGate] ?: -45f,
        inputSensitivity = this[K.sensitivity] ?: 1.0f,
        latencyCalibrationMs = this[K.latency] ?: 0,
        hapticsEnabled = this[K.haptics] ?: true,
        cpuThreads = this[K.cpuThreads] ?: 0,
        contextSize = this[K.contextSize] ?: 2048,
        temperature = this[K.temperature] ?: 0.6f,
        maxTokens = this[K.maxTokens] ?: 256,
        modelPath = this[K.modelPath],
        metronomeBpm = this[K.metronomeBpm] ?: 96,
        tunerPreset = runCatching { Tuning.valueOf(this[K.tunerPreset] ?: Tuning.STANDARD.name) }.getOrDefault(Tuning.STANDARD),
        referencePitchHz = this[K.referencePitch] ?: 440
    )

    private object K {
        val themeMode = stringPreferencesKey("theme_mode")
        val coachLanguage = stringPreferencesKey("coach_language")
        val showDebug = booleanPreferencesKey("show_debug")
        val noiseGate = floatPreferencesKey("noise_gate_db")
        val sensitivity = floatPreferencesKey("sensitivity")
        val latency = intPreferencesKey("latency_ms")
        val haptics = booleanPreferencesKey("haptics")
        val cpuThreads = intPreferencesKey("cpu_threads")
        val contextSize = intPreferencesKey("context_size")
        val temperature = floatPreferencesKey("temperature")
        val maxTokens = intPreferencesKey("max_tokens")
        val modelPath = stringPreferencesKey("model_path")
        val metronomeBpm = intPreferencesKey("metronome_bpm")
        val tunerPreset = stringPreferencesKey("tuner_preset")
        val referencePitch = intPreferencesKey("reference_pitch")
    }
}
