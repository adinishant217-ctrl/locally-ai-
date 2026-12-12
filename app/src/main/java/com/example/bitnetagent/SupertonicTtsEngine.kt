package com.example.bitnetagent

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Offline Hindi/English speech output using Supertonic-3 INT8 via Sherpa-ONNX.
 * The runtime and model are created only for playback and released afterwards.
 */
class SupertonicTtsEngine(private val context: Context) {
    suspend fun speak(text: String, speed: Float = 1.0f) = withContext(Dispatchers.IO) {
        require(text.isNotBlank()) { "Nothing to speak." }
        val modelDir = installModelAssets()
        val model = OfflineTtsModelConfig(
            supertonic = OfflineTtsSupertonicModelConfig(
                durationPredictor = File(modelDir, "duration_predictor.int8.onnx").absolutePath,
                textEncoder = File(modelDir, "text_encoder.int8.onnx").absolutePath,
                vectorEstimator = File(modelDir, "vector_estimator.int8.onnx").absolutePath,
                vocoder = File(modelDir, "vocoder.int8.onnx").absolutePath,
                ttsJson = File(modelDir, "tts.json").absolutePath,
                unicodeIndexer = File(modelDir, "unicode_indexer.bin").absolutePath,
                voiceStyle = File(modelDir, "voice.bin").absolutePath,
            ),
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val tts = OfflineTts(config = OfflineTtsConfig(model = model))
        var track: AudioTrack? = null
        try {
            val language = if (text.any { it in HINDI_UNICODE_RANGE }) "hi" else "en"
            val generated = tts.generateWithConfig(
                text = text,
                config = GenerationConfig(
                    sid = 0,
                    speed = speed.coerceIn(0.8f, 1.2f),
                    numSteps = 8,
                    extra = mapOf("lang" to language),
                ),
            )
            val samples = generated.samples
            if (samples.isEmpty()) return@withContext

            val minBuffer = AudioTrack.getMinBufferSize(
                generated.sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
            )
            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(generated.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuffer, 16 * 1024))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = audioTrack
            audioTrack.play()

            var offset = 0
            while (offset < samples.size && currentCoroutineContext().isActive) {
                val count = minOf(4096, samples.size - offset)
                val written = audioTrack.write(
                    samples,
                    offset,
                    count,
                    AudioTrack.WRITE_BLOCKING,
                )
                check(written > 0) { "Audio output failed ($written)." }
                offset += written
            }

            while (
                currentCoroutineContext().isActive &&
                audioTrack.playbackHeadPosition.toLong() < samples.size.toLong()
            ) {
                delay(25)
            }
        } finally {
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            runCatching { track?.stop() }
            runCatching { track?.release() }
            tts.release()
        }
    }

    private fun installModelAssets(): File {
        val directory = File(context.filesDir, "voice-models/supertonic-3-int8")
        directory.mkdirs()
        val files = listOf(
            "supertonic-duration_predictor.int8.onnx" to "duration_predictor.int8.onnx",
            "supertonic-text_encoder.int8.onnx" to "text_encoder.int8.onnx",
            "supertonic-vector_estimator.int8.onnx" to "vector_estimator.int8.onnx",
            "supertonic-vocoder.int8.onnx" to "vocoder.int8.onnx",
            "supertonic-tts.json" to "tts.json",
            "supertonic-unicode_indexer.bin" to "unicode_indexer.bin",
            "supertonic-voice.bin" to "voice.bin",
        )
        for ((assetName, fileName) in files) {
            val target = File(directory, fileName)
            if (target.isFile && target.length() > MINIMUM_ASSET_BYTES) continue
            val temporary = File(directory, "$fileName.installing")
            context.assets.open("models/$assetName").use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output, bufferSize = 1024 * 1024)
                    output.fd.sync()
                }
            }
            check(temporary.length() > MINIMUM_ASSET_BYTES) {
                "Bundled TTS asset is incomplete: $assetName"
            }
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Could not install TTS asset: $fileName" }
        }
        return directory
    }

    companion object {
        private const val MINIMUM_ASSET_BYTES = 512L
        private val HINDI_UNICODE_RANGE = '\u0900'..'\u097F'
    }
}
