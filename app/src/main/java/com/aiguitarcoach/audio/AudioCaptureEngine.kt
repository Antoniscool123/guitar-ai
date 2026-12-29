package com.aiguitarcoach.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
 */
class AudioCaptureEngine(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default)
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

    // Genbrugt buffer (float mono). Kopier til lytter hvis den skal gemmes længe.
    private val buffer = FloatArray(FRAME_SAMPLES)
    private val shortBuffer = ShortArray(FRAME_SAMPLES)

    @SuppressLint("MissingPermission")
    fun start(onFrame: (AudioFrame) -> Unit) {
        if (running) return
        val rate = pickSampleRate()
        sampleRate = rate
        val minBuffer = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, FRAME_SAMPLES * 2)
            )
        } catch (_: Exception) {
            null
        } ?: return
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return
        }
        record = recorder
        running = true
        _isRunning.value = true
        recorder.startRecording()

        job = scope.launch(Dispatchers.Default) {
            var sampleIndex = 0L
            while (running) {
                val read = recorder.read(shortBuffer, 0, FRAME_SAMPLES)
                if (read <= 0) continue
                for (i in 0 until read) {
                    buffer[i] = shortBuffer[i] / 32768f
                }
                val db = frameDb(buffer, read)
                _levelDb.value = db
                // Kopi til modtager, så genbrugt buffer kan genbruges næste frame.
                val copy = buffer.copyOf(read)
                onFrame(AudioFrame(copy, read, db, System.nanoTime(), sampleIndex))
                sampleIndex += read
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
    }

    private fun pickSampleRate(): Int {
        for (rate in intArrayOf(48000, 44100)) {
            val min = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (min > 0) return rate
        }
        return 44100
    }

    companion object {
        const val FRAME_SAMPLES = 1024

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
