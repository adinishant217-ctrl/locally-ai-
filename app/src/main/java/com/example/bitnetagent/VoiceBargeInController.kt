package com.example.bitnetagent

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Lightweight voice-activity monitor used only while TTS is speaking.
 * Requires Android acoustic echo cancellation so the assistant does not mistake its
 * own loudspeaker output for the user's interruption.
 */
class VoiceBargeInController(private val context: Context) {
    suspend fun captureSpeech(onSpeechDetected: () -> Unit): FloatArray? =
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) return@withContext null

            // Without hardware/software AEC, listening during speaker playback would often
            // trigger on the assistant's own voice. The visible Mic button remains a fallback.
            if (!AcousticEchoCanceler.isAvailable()) return@withContext null

            val sampleRate = 16_000
            val minBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) return@withContext null

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, 4096),
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@withContext null
            }

            val echo = runCatching {
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
            if (echo == null) {
                recorder.release()
                return@withContext null
            }
            val noise = if (NoiseSuppressor.isAvailable()) runCatching {
                NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull() else null

            try {
                recorder.startRecording()
                val frame = ShortArray(320) // 20 ms at 16 kHz
                val captured = ArrayList<Short>(sampleRate * MAX_CAPTURE_SECONDS)
                var noiseFloor = 0.006
                var speechFrames = 0
                var silenceFrames = 0
                var detected = false
                val startedAt = SystemClock.elapsedRealtime()

                while (currentCoroutineContext().isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    if (!detected && elapsed > MAX_WAIT_MS) break
                    if (detected && elapsed > MAX_CAPTURE_MS) break

                    val count = recorder.read(frame, 0, frame.size)
                    if (count < 0) break
                    if (count == 0) continue

                    var energy = 0.0
                    var peak = 0
                    for (i in 0 until count) {
                        val value = frame[i].toInt()
                        val absolute = kotlin.math.abs(value)
                        if (absolute > peak) peak = absolute
                        val normalized = value / 32768.0
                        energy += normalized * normalized
                    }
                    val rms = sqrt(energy / count)
                    val threshold = maxOf(0.018, noiseFloor * 3.2)

                    if (!detected) {
                        noiseFloor = (noiseFloor * 0.97) + (rms * 0.03)
                        if (elapsed > 250 && rms > threshold && peak > 1_800) {
                            speechFrames++
                        } else {
                            speechFrames = 0
                        }
                        if (speechFrames >= REQUIRED_SPEECH_FRAMES) {
                            detected = true
                            onSpeechDetected()
                            for (i in 0 until count) captured.add(frame[i])
                        }
                    } else {
                        for (i in 0 until count) captured.add(frame[i])
                        if (rms < 0.010) silenceFrames++ else silenceFrames = 0
                        if (silenceFrames >= REQUIRED_SILENCE_FRAMES) break
                    }
                }

                if (!detected || captured.size < sampleRate / 4) return@withContext null
                FloatArray(captured.size) { captured[it] / 32768.0f }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                runCatching { echo.release() }
                runCatching { noise?.release() }
            }
        }

    companion object {
        private const val MAX_WAIT_MS = 90_000L
        private const val MAX_CAPTURE_MS = 18_000L
        private const val MAX_CAPTURE_SECONDS = 18
        private const val REQUIRED_SPEECH_FRAMES = 3
        private const val REQUIRED_SILENCE_FRAMES = 38
    }
}
