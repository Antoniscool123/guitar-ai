package com.aiguitarcoach.di

import com.aiguitarcoach.ai.ApiKeyStore
import com.aiguitarcoach.ai.CloudConfigRepository
import com.aiguitarcoach.ai.CloudLlmEngine
import com.aiguitarcoach.ai.CoachFallbackEngine
import com.aiguitarcoach.ai.ExerciseGenerator
import com.aiguitarcoach.ai.GearVisionScanner
import com.aiguitarcoach.ai.ModelManager
import com.aiguitarcoach.ai.ToneGenerator
import com.aiguitarcoach.audio.AudioCaptureEngine
import com.aiguitarcoach.audio.ChordMatcher
import com.aiguitarcoach.audio.MetronomeEngine
import com.aiguitarcoach.audio.OnsetDetector
import com.aiguitarcoach.audio.YinPitchDetector
import com.aiguitarcoach.data.AmpToneRepository
import com.aiguitarcoach.data.ExerciseRepository
import com.aiguitarcoach.data.LocalDatabase
import com.aiguitarcoach.data.SettingsRepository
import android.content.Context

/**
 * Manuel DI (ingen Hilt/KSP) — forudsigelig i hovedløs CI.
 * Ejes af GuitarCoachApp og deles til alle ViewModels.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: LocalDatabase = LocalDatabase(appContext)
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val exerciseRepository: ExerciseRepository = ExerciseRepository(appContext, database)
    val modelManager: ModelManager = ModelManager(appContext)

    val audioCaptureEngine: AudioCaptureEngine = AudioCaptureEngine(appContext = appContext)
    val yinPitchDetector: YinPitchDetector = YinPitchDetector()
    val onsetDetector: OnsetDetector = OnsetDetector()
    val chordMatcher: ChordMatcher = ChordMatcher()
    val metronomeEngine: MetronomeEngine = MetronomeEngine()

    val coachFallbackEngine: CoachFallbackEngine = CoachFallbackEngine()

    private val apiKeyStore: ApiKeyStore = ApiKeyStore(appContext)
    val cloudConfigRepository: CloudConfigRepository = CloudConfigRepository(appContext, apiKeyStore)
    val cloudLlmEngine: CloudLlmEngine = CloudLlmEngine(cloudConfigRepository, coachFallbackEngine)
    val exerciseGenerator: ExerciseGenerator = ExerciseGenerator(cloudLlmEngine)

    val ampToneRepository: AmpToneRepository = AmpToneRepository(database)
    val toneGenerator: ToneGenerator = ToneGenerator(cloudLlmEngine)
    val gearVisionScanner: GearVisionScanner = GearVisionScanner(cloudLlmEngine)
}
