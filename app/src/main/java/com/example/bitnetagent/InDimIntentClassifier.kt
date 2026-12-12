package com.example.bitnetagent

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.LongBuffer
import java.util.Locale

/**
 * InDIM-small 32M classifier for short native-script Indic voice commands.
 *
 * The classifier has 60 MASSIVE labels and no "other" class. We therefore keep the
 * deterministic English/Hinglish rules first and accept InDIM predictions only above
 * a confidence threshold. Low-confidence and out-of-domain requests go to BitNet.
 */
object InDimIntentClassifier {
    private const val MAX_TOKENS = 96
    private const val MIN_CONFIDENCE = 0.70f
    private val lock = Any()

    @Volatile private var loaded: LoadedModel? = null

    private data class LoadedModel(
        val environment: OrtEnvironment,
        val session: OrtSession,
        val vocabulary: Map<String, Int>,
        val labels: List<String>,
        val clsId: Long,
        val sepId: Long,
        val padId: Long,
        val unkId: Long,
    )

    suspend fun classify(context: Context, text: String): RoutedTask = withContext(Dispatchers.IO) {
        val rules = AssistantTaskRouter.classify(text)
        if (rules.task != AssistantTask.GENERAL_REASONING && rules.confidence >= 0.85f) {
            return@withContext rules
        }
        // The intent model was trained on native-script Indic utterances, not romanized Hinglish.
        if (text.none { it in DEVANAGARI_RANGE }) return@withContext rules

        val model = runCatching { load(context) }.getOrNull() ?: return@withContext rules
        val prediction = runCatching { infer(model, text) }.getOrNull() ?: return@withContext rules
        if (prediction.second < MIN_CONFIDENCE) return@withContext rules

        val task = taskForLabel(prediction.first) ?: return@withContext rules
        RoutedTask(task, prediction.second, requiresConfirmation = task == AssistantTask.PHONE_CONTROL)
    }

    fun release() {
        synchronized(lock) {
            runCatching { loaded?.session?.close() }
            loaded = null
        }
    }

    private fun load(context: Context): LoadedModel {
        loaded?.let { return it }
        synchronized(lock) {
            loaded?.let { return it }
            val modelFile = installAsset(
                context,
                "models/indim-intent-model.onnx",
                "router/indim-intent-model.onnx",
                100_000_000L,
            )
            val tokenizerFile = installAsset(
                context,
                "models/indim-tokenizer.json",
                "router/tokenizer.json",
                1_000_000L,
            )
            val labelsFile = installAsset(
                context,
                "models/indim-cbx_config.json",
                "router/cbx_config.json",
                1_000L,
            )
            val configFile = installAsset(
                context,
                "models/indim-config.json",
                "router/config.json",
                1_000L,
            )

            val tokenizer = JSONObject(tokenizerFile.readText())
            val vocabObject = tokenizer.getJSONObject("model").getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabObject.length())
            val keys = vocabObject.keys()
            while (keys.hasNext()) {
                val token = keys.next()
                vocab[token] = vocabObject.getInt(token)
            }

            val labels = readLabels(configFile, labelsFile)
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
            }
            val environment = OrtEnvironment.getEnvironment()
            val session = try {
                environment.createSession(modelFile.absolutePath, options)
            } finally {
                options.close()
            }

            val instance = LoadedModel(
                environment = environment,
                session = session,
                vocabulary = vocab,
                labels = labels,
                clsId = vocab["[CLS]"]?.toLong() ?: 1L,
                sepId = vocab["[SEP]"]?.toLong() ?: 2L,
                padId = vocab["[PAD]"]?.toLong() ?: 0L,
                unkId = vocab["[UNK]"]?.toLong() ?: 3L,
            )
            loaded = instance
            return instance
        }
    }

    private fun infer(model: LoadedModel, text: String): Pair<String, Float> {
        val tokenIds = wordPieceIds(text, model)
        val ids = LongArray(MAX_TOKENS) { model.padId }
        val mask = LongArray(MAX_TOKENS)
        val count = minOf(tokenIds.size, MAX_TOKENS - 2)
        ids[0] = model.clsId
        mask[0] = 1L
        for (index in 0 until count) {
            ids[index + 1] = tokenIds[index]
            mask[index + 1] = 1L
        }
        ids[count + 1] = model.sepId
        mask[count + 1] = 1L

        val inputs = LinkedHashMap<String, OnnxTensor>()
        val names = model.session.inputNames
        if ("input_ids" in names) {
            inputs["input_ids"] = OnnxTensor.createTensor(
                model.environment,
                LongBuffer.wrap(ids),
                longArrayOf(1, MAX_TOKENS.toLong()),
            )
        }
        if ("attention_mask" in names) {
            inputs["attention_mask"] = OnnxTensor.createTensor(
                model.environment,
                LongBuffer.wrap(mask),
                longArrayOf(1, MAX_TOKENS.toLong()),
            )
        }
        if ("token_type_ids" in names) {
            inputs["token_type_ids"] = OnnxTensor.createTensor(
                model.environment,
                LongBuffer.wrap(LongArray(MAX_TOKENS)),
                longArrayOf(1, MAX_TOKENS.toLong()),
            )
        }
        check(inputs.isNotEmpty()) { "InDIM ONNX input names were not recognized." }

        val result = try {
            model.session.run(inputs)
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
        try {
            val output = result[0] as OnnxTensor
            val buffer = output.floatBuffer
            val logits = FloatArray(buffer.remaining())
            buffer.get(logits)
            check(logits.isNotEmpty()) { "InDIM returned empty logits." }
            val maxLogit = logits.maxOrNull() ?: 0f
            val exponentials = logits.map { kotlin.math.exp((it - maxLogit).toDouble()) }
            val denominator = exponentials.sum().coerceAtLeast(1e-12)
            val best = logits.indices.maxByOrNull { logits[it] } ?: 0
            val confidence = (exponentials[best] / denominator).toFloat()
            val label = model.labels.getOrNull(best) ?: return "unknown" to confidence
            return label to confidence
        } finally {
            result.close()
        }
    }

    private fun wordPieceIds(text: String, model: LoadedModel): LongArray {
        val normalized = text.lowercase(Locale.ROOT)
            .replace(Regex("[\\p{P}\\p{S}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty()) return longArrayOf(model.unkId)

        val output = ArrayList<Long>()
        for (word in normalized.split(' ')) {
            if (word.isBlank()) continue
            val points = word.codePoints().toArray()
            if (points.size > 100) {
                output += model.unkId
                continue
            }
            var start = 0
            val pieces = ArrayList<Long>()
            var failed = false
            while (start < points.size) {
                var end = points.size
                var found: Int? = null
                while (end > start) {
                    val raw = buildString {
                        for (i in start until end) appendCodePoint(points[i])
                    }
                    val candidate = if (start == 0) raw else "##$raw"
                    found = model.vocabulary[candidate]
                    if (found != null) break
                    end--
                }
                if (found == null) {
                    failed = true
                    break
                }
                pieces += found.toLong()
                start = end
            }
            if (failed) output += model.unkId else output.addAll(pieces)
            if (output.size >= MAX_TOKENS - 2) break
        }
        return output.toLongArray()
    }

    private fun readLabels(configFile: File, labelsFile: File): List<String> {
        val config = JSONObject(configFile.readText())
        val labels = JSONObject(labelsFile.readText())
        val idToLabel = config.optJSONObject("id2label") ?: labels.optJSONObject("id2label")
        if (idToLabel != null) {
            return (0 until idToLabel.length()).map { id ->
                idToLabel.optString(id.toString(), "unknown_$id")
            }
        }
        val array = labels.optJSONArray("labels") ?: config.optJSONArray("labels")
        if (array != null) return (0 until array.length()).map { array.optString(it) }
        error("InDIM label mapping is missing.")
    }

    private fun taskForLabel(label: String): AssistantTask? = when {
        label.startsWith("alarm_") ||
            label.startsWith("audio_volume_") ||
            label.startsWith("iot_") ||
            label.startsWith("music_") ||
            label.startsWith("play_") ||
            label.startsWith("calendar_") ||
            label.startsWith("datetime_") -> AssistantTask.PHONE_CONTROL

        label == "news_query" ||
            label == "weather_query" ||
            label.startsWith("transport_") ||
            label.startsWith("takeaway_") -> AssistantTask.WEB_SEARCH

        label.startsWith("email_") ||
            label.startsWith("social_") ||
            label.startsWith("lists_") -> AssistantTask.WRITING

        label.startsWith("qa_") ||
            label.startsWith("general_") ||
            label.startsWith("recommendation_") -> AssistantTask.GENERAL_REASONING

        else -> null
    }

    private fun installAsset(
        context: Context,
        assetPath: String,
        relativePath: String,
        minimumBytes: Long,
    ): File {
        val target = File(context.filesDir, relativePath)
        if (target.isFile && target.length() >= minimumBytes) return target
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, "${target.name}.installing")
        context.assets.open(assetPath).use { input ->
            temporary.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        check(temporary.length() >= minimumBytes) { "Bundled router asset is incomplete: $assetPath" }
        if (target.exists()) target.delete()
        check(temporary.renameTo(target)) { "Could not install router asset: $assetPath" }
        return target
    }

    private val DEVANAGARI_RANGE = '\u0900'..'\u097F'
}
