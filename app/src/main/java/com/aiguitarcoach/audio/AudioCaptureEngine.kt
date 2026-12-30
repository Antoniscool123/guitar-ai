package com.aiguitarcoach.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.sqrt

data class AudioFrame(
    val samples: FloatArray,
    val length: Int,
    val rmsDb: Double,
    val timestampNs: Long,
    val sampleIndex: Long
) {
    // FloatArray i data class kræver manuel equals; vi bruger identitet bevidst.
    override fun equals(other: Any?): Boolean =
        other is AudioFrame && timestampNs == other.timestampNs && length == other.length

    override fun hashCode(): Int = timestampNs.hashCode() * 31 + length
}

/**
 * Dedikeret capture-loop på højprioritetstråd.
 * Genbruger én FloatArray-buffer (ingen allokering pr. frame i hot path),
 * beregner RMS/dB og leverer frames via callback + StateFlow-niveau.
 * Mikrofonen stoppes deterministisk i stop() (kaldes fra ON_PAUSE/ON_STOP).
 *
 * Omarbejdet til rigtig guitar (akustisk + elektrisk):
 * - AudioSource UNPROCESSED hvor enheden understøtter det (ellers
 *   VOICE_RECOGNITION, så MIC) — telefonens tale-filtre (støjreduktion,
 *   ekko-annullering, AGC) dræber ellers sustain og klikker ved anslag.
 * - NoiseSuppressor/AcousticEchoCanceler/AutomaticGainControl slås
 *   eksplicit fra på audio-sessionen, hvis de er tilgængelige.
 * - Enhedens native output-sample-rate (44100/48000) bruges, når muligt.
 * - Frames er nu 2048 samples (~46 ms) med 512-sample hop (~75 % overlap):
 *   YIN ser ~3,8 hele perioder af E2 (82,4 Hz) og opdaterer alligevel
 *   hver ~11 ms, så tuner/Øv føles øjeblikkelige uden underruns.
 */
class AudioCaptureEngine(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    private val appContext: Context? = null
) {
    @Volatile
    var sampleRate: Int = 44100
        private set

    private var record: AudioRecord? = null
    private var job: Job? = null
    @Volatile
    private var running = false

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _levelDb = MutableStateFlow(-120.0)
    val levelDb: StateFlow<Double> = _levelDb.asStateFlow()

    // Rullende analysevindue (2048) + lille læsebuffer (512). Kopi til
    // modtager pr. emission, så vinduet kan genbruges med det samme.
    private val window = FloatArray(WINDOW_SAMPLES)
    private val shortBuffer = ShortArray(HOP_SAMPLES)
    private val activeEffects = mutableListOf<AudioEffect>()

    @SuppressLint("MissingPermission")
    fun start(onFrame: (AudioFrame) -> Unit) {
        if (running) return
        val audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val rate = pickSampleRate(audioManager)
        sampleRate = rate
        val minBuffer = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(HOP_SAMPLES * 2)
        val bufferBytes = maxOf(minBuffer * 2, WINDOW_SAMPLES * 2)

        var recorder: AudioRecord? = null
        for (source in orderedAudioSources(audioManager)) {
            val candidate = try {
                AudioRecord(
                    source,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                recorder = candidate
                break
            }
            runCatching { candidate?.release() }
        }
        val rec = recorder ?: return
        record = rec
        disableSpeechEffects(rec)
        running = true
        _isRunning.value = true
        rec.startRecording()

        job = scope.launch(Dispatchers.Default) {
            var totalRead = 0L
            var windowFilled = 0
            while (running) {
                val read = rec.read(shortBuffer, 0, HOP_SAMPLES)
                if (read <= 0) continue
                totalRead += read
                val overflow = windowFilled + read - WINDOW_SAMPLES
                if (overflow > 0) {
                    System.arraycopy(window, overflow, window, 0, windowFilled - overflow)
                    windowFilled -= overflow
                }
                for (i in 0 until read) {
                    window[windowFilled + i] = shortBuffer[i] / 32768f
                }
                windowFilled += read
                if (windowFilled == WINDOW_SAMPLES) {
                    val db = frameDb(window, WINDOW_SAMPLES)
                    _levelDb.value = db
                    // Kopi til modtager, så vinduet kan genbruges næste hop.
                    val copy = window.copyOf(WINDOW_SAMPLES)
                    onFrame(
                        AudioFrame(
                            samples = copy,
                            length = WINDOW_SAMPLES,
                            rmsDb = db,
                            timestampNs = System.nanoTime(),
                            sampleIndex = totalRead - WINDOW_SAMPLES
                        )
                    )
                }
            }
        }
    }

    fun stop() {
        running = false
        job?.cancel()
        job = null
        _isRunning.value = false
        _levelDb.value = -120.0
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        for (effect in activeEffects) {
            runCatching { effect.release() }
        }
        activeEffects.clear()
    }

    /** Rækkefølge: UNPROCESSED (hvis understøttet) → VOICE_RECOGNITION → MIC. */
    private fun orderedAudioSources(audioManager: AudioManager?): List<Int> {
        val sources = mutableListOf<Int>()
        val unprocessedSupported = audioManager
            ?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            ?.toBooleanStrictOrNull() == true
        if (unprocessedSupported) {
            sources.add(MediaRecorder.AudioSource.UNPROCESSED)
        }
        sources.add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        sources.add(MediaRecorder.AudioSource.MIC)
        return sources
    }

    /** Slå tale-forarbejdning (støjreduktion/ekko/AGC) fra på optagesessionen. */
    private fun disableSpeechEffects(recorder: AudioRecord) {
        val sessionId = recorder.audioSessionId
        if (sessionId <= 0) return
        try {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(sessionId)?.let { effect ->
                    effect.enabled = false
                    activeEffects.add(effect)
                }
            }
        } catch (_: Exception) {
            // Best effort — UNPROCESSED-kilden er hovedforsvaret.
        }
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(sessionId)?.let { effect ->
                    effect.enabled = false
                    activeEffects.add(effect)
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(sessionId)?.let { effect ->
                    effect.enabled = false
                    activeEffects.add(effect)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun pickSampleRate(audioManager: AudioManager?): Int {
        val native = audioManager
            ?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            ?.toIntOrNull()
        if (native != null && (native == 44100 || native == 48000)) {
            val min = AudioRecord.getMinBufferSize(
                native, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (min > 0) return native
        }
        for (rate in intArrayOf(48000, 44100)) {
            val min = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (min > 0) return rate
        }
        return 44100
    }

    companion object {
        /** Analysevindue: 2048 samples (~46 ms ved 44,1 kHz) — ser E2's perioder. */
        const val WINDOW_SAMPLES = 2048

        /** Hop mellem vinduer: 512 samples (~75 % overlap, ~11 ms respons). */
        const val HOP_SAMPLES = 512

        /** Til bagudkompatibilitet: læse-hopstørrelsen (var tidligere frame-størrelsen). */
        const val FRAME_SAMPLES = HOP_SAMPLES

        fun frameDb(samples: FloatArray, length: Int): Double {
            if (length <= 0) return -120.0
            var sum = 0.0
            for (i in 0 until length) {
                val v = samples[i].toDouble()
                sum += v * v
            }
            val rms = sqrt(sum / length)
            if (rms <= 1e-9) return -120.0
            return 20.0 * log10(rms)
        }
    }
}
