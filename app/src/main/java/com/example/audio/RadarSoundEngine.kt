package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

enum class RadarSoundEffect {
    SONAR_PING,
    TARGET_LOCK,
    SCAN_PULSE,
    ALIGNED_CHIME,
    BEARING_LOCKED,
    CHECKPOINT_PIN,
    UI_TICK,
}

/**
 * Pure-Kotlin procedural audio synthesizer for SignalRadar tactical sonar and UI feedback.
 * Pre-generates smooth-enveloped 16-bit PCM waveforms off the main thread and plays them
 * via AudioTrack without requiring external audio assets or special Android permissions.
 */
class RadarSoundEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    private val released = AtomicBoolean(false)
    private val lastPlayedMs = mutableMapOf<RadarSoundEffect, AtomicLong>()

    @Volatile
    private var samples: Map<RadarSoundEffect, ShortArray> = emptyMap()

    init {
        RadarSoundEffect.entries.forEach { effect ->
            lastPlayedMs[effect] = AtomicLong(0L)
        }
        scope.launch {
            samples = RadarSoundEffect.entries.associateWith { synthesize(it) }
        }
    }

    fun play(effect: RadarSoundEffect, enabled: Boolean) {
        if (!enabled || released.get()) return
        val now = System.currentTimeMillis()
        val cooldown = cooldownMs(effect)
        val tracker = lastPlayedMs[effect] ?: return
        val prev = tracker.get()
        if (now - prev < cooldown) return
        if (!tracker.compareAndSet(prev, now)) return

        scope.launch {
            if (released.get()) return@launch
            val pcm = samples[effect] ?: synthesize(effect)
            playPcmBuffer(pcm)
        }
    }

    fun release() {
        released.set(true)
        scope.cancel()
    }

    private fun cooldownMs(effect: RadarSoundEffect): Long = when (effect) {
        RadarSoundEffect.SONAR_PING -> 2_200L
        RadarSoundEffect.ALIGNED_CHIME -> 3_500L
        RadarSoundEffect.BEARING_LOCKED -> 2_500L
        RadarSoundEffect.SCAN_PULSE -> 400L
        RadarSoundEffect.TARGET_LOCK -> 120L
        RadarSoundEffect.CHECKPOINT_PIN -> 200L
        RadarSoundEffect.UI_TICK -> 65L
    }

    private fun playPcmBuffer(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        runCatching {
            val byteCount = pcm.size * 2
            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufferSize = maxOf(byteCount, minBuffer.coerceAtLeast(byteCount))
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            try {
                if (track.state != AudioTrack.STATE_INITIALIZED) return
                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = ((pcm.size.toLong() * 1000L) / SAMPLE_RATE_HZ) + 35L
                Thread.sleep(durationMs)
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 22_050

        internal fun synthesize(effect: RadarSoundEffect): ShortArray = when (effect) {
            RadarSoundEffect.SONAR_PING -> buildSonarPing()
            RadarSoundEffect.TARGET_LOCK -> buildTwoTone(
                f1 = 880.0,
                dur1Ms = 68,
                f2 = 1318.5,
                dur2Ms = 115,
                gapMs = 14,
                gain = 0.24,
            )
            RadarSoundEffect.SCAN_PULSE -> buildChirp(
                startHz = 520.0,
                endHz = 1120.0,
                durationMs = 165,
                gain = 0.22,
            )
            RadarSoundEffect.ALIGNED_CHIME -> buildChord(
                freqs = doubleArrayOf(1046.5, 1567.98),
                durationMs = 240,
                gain = 0.20,
            )
            RadarSoundEffect.BEARING_LOCKED -> buildArpeggio(
                freqs = doubleArrayOf(783.99, 1046.5, 1567.98),
                noteMs = 65,
                gain = 0.22,
            )
            RadarSoundEffect.CHECKPOINT_PIN -> buildTwoTone(
                f1 = 740.0,
                dur1Ms = 65,
                f2 = 1108.7,
                dur2Ms = 110,
                gapMs = 12,
                gain = 0.22,
            )
            RadarSoundEffect.UI_TICK -> buildTick(freqHz = 1420.0, durationMs = 28, gain = 0.14)
        }

        private fun buildSonarPing(): ShortArray {
            val count = (SAMPLE_RATE_HZ * 260) / 1000
            return ShortArray(count) { i ->
                val t = i.toDouble() / SAMPLE_RATE_HZ
                val attack = min(1.0, i / (SAMPLE_RATE_HZ * 0.008))
                val decay = exp(-t * 14.5)
                val fundamental = sin(2.0 * PI * 1160.0 * t)
                val overtone = 0.22 * sin(2.0 * PI * 2320.0 * t) * exp(-t * 24.0)
                val sample = (fundamental + overtone) * attack * decay * 0.19
                toPcm16(sample)
            }
        }

        private fun buildTwoTone(
            f1: Double,
            dur1Ms: Int,
            f2: Double,
            dur2Ms: Int,
            gapMs: Int,
            gain: Double,
        ): ShortArray {
            val n1 = (SAMPLE_RATE_HZ * dur1Ms) / 1000
            val gap = (SAMPLE_RATE_HZ * gapMs) / 1000
            val n2 = (SAMPLE_RATE_HZ * dur2Ms) / 1000
            val total = n1 + gap + n2
            return ShortArray(total) { i ->
                val sample = when {
                    i < n1 -> toneSample(i, n1, f1, gain * 0.88)
                    i >= n1 + gap -> toneSample(i - n1 - gap, n2, f2, gain)
                    else -> 0.0
                }
                toPcm16(sample)
            }
        }

        private fun buildArpeggio(
            freqs: DoubleArray,
            noteMs: Int,
            gain: Double,
        ): ShortArray {
            val perNote = (SAMPLE_RATE_HZ * noteMs) / 1000
            val total = perNote * freqs.size
            return ShortArray(total) { i ->
                val noteIdx = (i / perNote).coerceIn(0, freqs.lastIndex)
                val localIdx = i % perNote
                val sample = toneSample(localIdx, perNote, freqs[noteIdx], gain)
                toPcm16(sample)
            }
        }

        private fun buildChirp(
            startHz: Double,
            endHz: Double,
            durationMs: Int,
            gain: Double,
        ): ShortArray {
            val count = (SAMPLE_RATE_HZ * durationMs) / 1000
            val durationSec = durationMs / 1000.0
            return ShortArray(count) { i ->
                val t = i.toDouble() / SAMPLE_RATE_HZ
                val progress = i.toDouble() / count
                val instantaneousPhase = 2.0 * PI * (
                    startHz * t + 0.5 * (endHz - startHz) * (t * t / durationSec)
                )
                val envelope = smoothEnvelope(i, count) * (1.0 - 0.35 * progress)
                toPcm16(sin(instantaneousPhase) * envelope * gain)
            }
        }

        private fun buildChord(
            freqs: DoubleArray,
            durationMs: Int,
            gain: Double,
        ): ShortArray {
            val count = (SAMPLE_RATE_HZ * durationMs) / 1000
            return ShortArray(count) { i ->
                val t = i.toDouble() / SAMPLE_RATE_HZ
                val attack = min(1.0, i / (SAMPLE_RATE_HZ * 0.010))
                val decay = exp(-t * 11.0)
                var sum = 0.0
                for (f in freqs) {
                    sum += sin(2.0 * PI * f * t)
                }
                val normalized = (sum / freqs.size) * attack * decay * gain
                toPcm16(normalized)
            }
        }

        private fun buildTick(freqHz: Double, durationMs: Int, gain: Double): ShortArray {
            val count = (SAMPLE_RATE_HZ * durationMs) / 1000
            return ShortArray(count) { i ->
                val t = i.toDouble() / SAMPLE_RATE_HZ
                val decay = exp(-t * 95.0)
                val attack = min(1.0, i / (SAMPLE_RATE_HZ * 0.002))
                toPcm16(sin(2.0 * PI * freqHz * t) * attack * decay * gain)
            }
        }

        private fun toneSample(index: Int, length: Int, freqHz: Double, gain: Double): Double {
            val t = index.toDouble() / SAMPLE_RATE_HZ
            val env = smoothEnvelope(index, length)
            val base = sin(2.0 * PI * freqHz * t)
            val harmonic = 0.16 * sin(2.0 * PI * freqHz * 2.0 * t)
            return (base + harmonic) * env * gain
        }

        private fun smoothEnvelope(index: Int, length: Int): Double {
            val fadeIn = min(1.0, index / (SAMPLE_RATE_HZ * 0.006))
            val remaining = (length - 1 - index).coerceAtLeast(0)
            val fadeOut = min(1.0, remaining / (SAMPLE_RATE_HZ * 0.018))
            return fadeIn * fadeOut
        }

        private fun toPcm16(value: Double): Short {
            return (value.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
