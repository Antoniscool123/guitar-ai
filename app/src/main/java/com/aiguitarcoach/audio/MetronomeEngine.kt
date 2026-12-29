package com.aiguitarcoach.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

enum class Subdivision(val beatsPerBeat: Float, val label: String) {
    QUARTER(1f, "1/4"),
    EIGHTH(2f, "1/8"),
    TRIPLET(3f, "Triol"),
    SIXTEENTH(4f, "1/16")
}

data class MetronomeConfig(
    val bpm: Int = 96,
    val beatsPerBar: Int = 4,
    val subdivision: Subdivision = Subdivision.QUARTER,
    val soundEnabled: Boolean = true
)

/**
 * Lav-latens metronom der SYNTERER klik via AudioTrack (ingen MediaPlayer).
 * Kører på en dedikeret coroutine; beat-flow bruges til UI-prikker.
 */
class MetronomeEngine(private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default)) {
    private var job: Job? = null
    private var track: AudioTrack? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentBeat = MutableStateFlow(0)
    val currentBeat: StateFlow<Int> = _currentBeat.asStateFlow()

    private val _currentSubdivision = MutableStateFlow(0)
    val currentSubdivision: StateFlow<Int> = _currentSubdivision.asStateFlow()

    @Volatile
    var config: MetronomeConfig = MetronomeConfig()
        private set

    fun start(config: MetronomeConfig, onBeat: (beatInBar: Int, subdivisionIndex: Int) -> Unit = { _, _ -> }) {
        this.config = config
        stop()
        _isPlaying.value = true
        job = scope.launch {
            var beat = 0
            var sub = 0
            while (true) {
                val cfg = config
                val bpm = cfg.bpm.coerceIn(30, 300)
                val intervalMs = (60_000.0 / (bpm * cfg.subdivision.beatsPerBeat)).toLong().coerceAtLeast(30L)
                val isAccent = sub == 0 && beat == 0
                val isDownbeatSub = sub == 0
                if (cfg.soundEnabled) playClick(accent = isDownbeatSub, strong = isAccent)
                _currentBeat.value = beat
                _currentSubdivision.value = sub
                onBeat(beat, sub)
                delay(intervalMs)
                sub++
                if (sub >= cfg.subdivision.beatsPerBeat.toInt()) {
                    sub = 0
                    beat = (beat + 1) % cfg.beatsPerBar.coerceAtLeast(1)
                }
            }
        }
    }

    fun setBpm(bpm: Int) {
        config = config.copy(bpm = bpm.coerceIn(30, 300))
    }

    fun stop() {
        job?.cancel()
        job = null
        _isPlaying.value = false
    }

    private fun playClick(accent: Boolean, strong: Boolean) {
        try {
            val sampleRate = 44100
            val durationMs = 45
            val frames = (sampleRate * durationMs / 1000)
            val buffer = ShortArray(frames)
            val freq = if (strong) 2000.0 else if (accent) 1500.0 else 1000.0
            val amplitude = if (strong) 0.9 else 0.6
            for (i in 0 until frames) {
                val t = i.toDouble() / sampleRate
                val envelope = (1.0 - i.toDouble() / frames)
                val sample = sin(2.0 * PI * freq * t) * amplitude * envelope
                buffer[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
            }
            val t = ensureTrack(sampleRate)
            t?.write(buffer, 0, buffer.size)
            t?.play()
        } catch (_: Exception) {
            // Lyd er best-effort; metronom-timing fortsætter stadig.
        }
    }

    private fun ensureTrack(sampleRate: Int): AudioTrack? {
        track?.let { if (it.state == AudioTrack.STATE_INITIALIZED) return it }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val created = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, 4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = created
        return created.run { if (state == AudioTrack.STATE_INITIALIZED) this else null }
    }

    fun release() {
        stop()
        runCatching { track?.stop(); track?.release() }
        track = null
    }

    companion object {
        /** Tap-tempo: gennemsnit af intervaller (ms) → BPM. */
        fun tapTempoBpm(intervalsMs: List<Long>): Int {
            if (intervalsMs.isEmpty()) return 96
            val avg = intervalsMs.average()
            if (avg <= 0) return 96
            return (60_000.0 / avg).toInt().coerceIn(30, 300)
        }

        fun tempoName(bpm: Int): String = when {
            bpm < 60 -> "Largo"
            bpm < 76 -> "Andante"
            bpm < 100 -> "Moderato"
            bpm < 120 -> "Allegro moderato"
            bpm < 156 -> "Allegro"
            bpm < 200 -> "Vivace"
            else -> "Presto"
        }
    }
}
