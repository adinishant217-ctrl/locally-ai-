package com.example.bitnetagent

import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.aatricks.llmedge.LLMEdge
import io.aatricks.llmedge.model.ModelPresets
import io.aatricks.llmedge.model.ModelSpec
import io.aatricks.llmedge.text.ChatSession
import io.aatricks.llmedge.text.ConversationWindow
import io.aatricks.llmedge.text.TextModelOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var editTextPrompt: EditText
    private lateinit var buttonSend: Button
    private lateinit var buttonCpuBenchmark: Button
    private lateinit var buttonGpuBenchmark: Button
    private lateinit var textViewResponse: TextView
    private lateinit var responseScroll: ScrollView
    private lateinit var edge: LLMEdge
    private lateinit var chatSession: ChatSession
    private var modelPrepared = false
    private var requestInFlight = false
    private val transcript = StringBuilder()

    private data class BenchmarkProfile(
        val name: String,
        val promptThreads: Int,
        val generationThreads: Int,
        val microBatch: Int,
        val batchSize: Int,
        val allowGpu: Boolean,
    )

    private data class BenchmarkResult(
        val profile: BenchmarkProfile,
        val tokensPerSecond: Float?,
        val generatedTokens: Long?,
        val decodeSeconds: Double?,
        val wallSeconds: Double,
        val accuracyPassed: Boolean,
        val accuracyAnswer: String,
    )

    private val systemPrompt =
        "You are a helpful, accurate offline phone assistant. Be concise, answer naturally, " +
            "and admit uncertainty. You cannot access the internet or control phone apps yet."

    private fun cachedBitNetFile(): File =
        File(
            filesDir,
            "hf-models/tdh111_bitnet-b1.58-2B-4T-GGUF/main/bitnet1582b4t-iq2_bn.gguf"
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        editTextPrompt = findViewById(R.id.editTextPrompt)
        buttonSend = findViewById(R.id.buttonSend)
        buttonCpuBenchmark = findViewById(R.id.buttonCpuBenchmark)
        buttonGpuBenchmark = findViewById(R.id.buttonGpuBenchmark)
        textViewResponse = findViewById(R.id.textViewResponse)
        responseScroll = findViewById(R.id.responseScroll)

        edge = LLMEdge.create(applicationContext, lifecycleScope)
        textViewResponse.text =
            "Your conversations run locally with Microsoft BitNet.\n\n" +
                "Checking for your downloaded model. Internet is only needed for the first download."
        buttonSend.setOnClickListener { sendMessage() }
        buttonCpuBenchmark.setOnClickListener { runCpuBenchmark() }
        buttonGpuBenchmark.setOnClickListener { runGpuBenchmark() }
    }

    private fun optionsFor(profile: BenchmarkProfile) = TextModelOptions(
        contextSize = 1536L,
        numThreads = profile.promptThreads,
        generationThreads = profile.generationThreads,
        temperature = 0.7f,
        useVulkan = profile.allowGpu,
        useFlashAttention = true,
        nUbatch = profile.microBatch,
    )

    private fun createLocalChatSession(
        modelFile: File,
        options: TextModelOptions = optionsFor(
            BenchmarkProfile("Default CPU", 4, 4, 128, 8, false)
        ),
        benchmarkMemory: Boolean = false,
    ): ChatSession {
        val localModel = ModelSpec.localFile(modelFile, ModelPresets.bitnet.hints)
        return edge.text.session(
            model = localModel,
            memory = if (benchmarkMemory) {
                ConversationWindow(maxTurns = 1, maxTokens = 500)
            } else {
                ConversationWindow(maxTurns = 3, maxTokens = 1000)
            },
            systemPrompt = systemPrompt,
            options = options,
        )
    }

    private suspend fun ensureLocalModel(): File {
        val cached = cachedBitNetFile()
        if (cached.isFile && cached.canRead() && cached.length() > 100L * 1024L * 1024L) {
            return cached
        }

        renderTranscript(
            "BitNet model not found locally. Connect to the internet for its one-time download."
        )
        val downloaded = edge.models.prefetch(ModelPresets.bitnet) { progress ->
            val total = progress.totalBytes
            val status = if (total != null && total > 0L) {
                val percent = (progress.downloadedBytes * 100L / total).coerceIn(0L, 100L)
                String.format(
                    Locale.US,
                    "Downloading BitNet… %d%% (%s / %s)",
                    percent,
                    formatBytes(progress.downloadedBytes),
                    formatBytes(total)
                )
            } else {
                String.format(
                    Locale.US,
                    "Downloading BitNet… %s",
                    formatBytes(progress.downloadedBytes)
                )
            }
            renderTranscript(status)
        }
        if (!downloaded.isFile || downloaded.length() <= 100L * 1024L * 1024L) {
            throw IllegalStateException("The downloaded BitNet model file is missing or incomplete.")
        }
        return downloaded
    }

    private fun sendMessage() {
        if (requestInFlight) return
        val message = editTextPrompt.text.toString().trim()
        if (message.isEmpty()) return

        setBusy(true)
        editTextPrompt.text.clear()
        transcript.append("You: ").append(message).append("\n\n")
        renderTranscript("Preparing BitNet…")

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val calculation = ArithmeticEvaluator.answerFor(message)
                if (calculation != null) {
                    transcript.append(calculation).append("\n\n")
                    renderTranscript()
                    return@launch
                }

                if (!modelPrepared) {
                    val modelFile = ensureLocalModel()
                    renderTranscript("Loading BitNet into memory…")
                    chatSession = createLocalChatSession(modelFile)
                    chatSession.prepare()
                    modelPrepared = true
                }

                renderTranscript("BitNet is thinking…")
                val startedAt = SystemClock.elapsedRealtime()
                val answer = chatSession.reply(message, maxTokens = 128, batchSize = 8)
                val elapsedSeconds = (SystemClock.elapsedRealtime() - startedAt) / 1000.0
                transcript.append("BitNet: ").append(answer.trim()).append("\n")
                    .append(String.format(Locale.US, "Generated in %.1f seconds", elapsedSeconds))
                    .append("\n\n")
                renderTranscript()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                transcript.append("BitNet: I couldn't complete that request.\n")
                    .append(error.message ?: error.javaClass.simpleName)
                    .append("\n\n")
                renderTranscript(
                    if (cachedBitNetFile().isFile) {
                        "The local model could not be loaded. Check storage and try again."
                    } else {
                        "Connect to the internet once to download the model, then future chats can work offline."
                    }
                )
            } catch (error: LinkageError) {
                transcript.append("BitNet runtime could not start: ")
                    .append(error.message ?: error.javaClass.simpleName)
                    .append("\n\n")
                renderTranscript("This device/runtime combination needs troubleshooting.")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun runCpuBenchmark() {
        runBenchmarkSuite(
            "CPU benchmark",
            listOf(
                // Keep the phone test conservative: one short sample, not three long runs.
                BenchmarkProfile("CPU safe (2 prompt / 2 generation)", 2, 2, 32, 4, false),
            )
        )
    }

    private fun runGpuBenchmark() {
        runBenchmarkSuite(
            "GPU-allowed benchmark",
            listOf(
                BenchmarkProfile("GPU allowed (2 prompt / 2 generation)", 2, 2, 32, 4, true)
            )
        )
    }

    private fun runBenchmarkSuite(title: String, profiles: List<BenchmarkProfile>) {
        if (requestInFlight) return
        setBusy(true)
        transcript.append("===== $title =====\n")
            .append("Same BitNet model, 1536 context, temperature 0.7 and fixed prompts. ")
            .append("A short warm-up runs before each timed sample.\n\n")
        renderTranscript("Benchmark starting… Keep the phone cool and leave the app in the foreground.")

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (profiles.any { it.allowGpu }) {
                    renderTranscript("Safely probing GPU support in an isolated worker…")
                    // llmedge performs this probe outside the app process so an incompatible
                    // Vulkan driver cannot directly crash the chat Activity during capability detection.
                    LLMEdge.probeImageBackendAvailability(applicationContext)
                    val availability = LLMEdge.getTextBackendAvailability(applicationContext)
                    val openCl = availability.openClAvailable
                    val vulkan = availability.vulkanAvailable
                    transcript.append(
                        "GPU capability probe: OpenCL=$openCl, Vulkan=$vulkan. " +
                            "The runtime can still fall back to CPU if GPU execution fails.\\n\\n"
                    )
                    if (!openCl && !vulkan) {
                        transcript.append("GPU test skipped: no usable text GPU backend was reported.\\n\\n")
                        renderTranscript()
                        return@launch
                    }
                }

                val modelFile = ensureLocalModel()
                val results = mutableListOf<BenchmarkResult>()

                for ((index, profile) in profiles.withIndex()) {
                    renderTranscript("Benchmark ${index + 1}/${profiles.size}: ${profile.name}…")
                    val options = optionsFor(profile)

                    val warmup = createLocalChatSession(modelFile, options, benchmarkMemory = true)
                    warmup.prepare()
                    warmup.reply("Reply with the single word READY.", maxTokens = 8, batchSize = 4)

                    val measured = createLocalChatSession(modelFile, options, benchmarkMemory = true)
                    measured.prepare()
                    val startedAt = SystemClock.elapsedRealtime()
                    measured.reply(
                        "Explain in four concise numbered points how a solar panel turns sunlight into electricity.",
                        maxTokens = 56,
                        batchSize = profile.batchSize,
                    )
                    val wallSeconds = (SystemClock.elapsedRealtime() - startedAt) / 1000.0
                    val metrics = edge.text.getLastGenerationMetrics()

                    val accuracySession =
                        createLocalChatSession(modelFile, options, benchmarkMemory = true)
                    accuracySession.prepare()
                    val arithmeticAnswer = accuracySession.reply(
                        "What is 347 multiplied by 28? Reply with only the number.",
                        maxTokens = 16,
                        batchSize = 4,
                    ).trim()
                    val accuracyPassed = Regex("\\b9716\\b").containsMatchIn(arithmeticAnswer)

                    results += BenchmarkResult(
                        profile = profile,
                        tokensPerSecond = metrics?.tokensPerSecond,
                        generatedTokens = metrics?.tokenCount,
                        decodeSeconds = metrics?.elapsedSeconds,
                        wallSeconds = wallSeconds,
                        accuracyPassed = accuracyPassed,
                        accuracyAnswer = arithmeticAnswer,
                    )
                }

                transcript.append("Results (measured on this phone):\n")
                results.forEach { result ->
                    transcript.append("• ").append(result.profile.name).append("\n")
                    transcript.append(
                        String.format(
                            Locale.US,
                            "  Decode: %s tok/s · %s tokens · %s s decode · %.1f s total\n",
                            result.tokensPerSecond?.let { String.format(Locale.US, "%.2f", it) } ?: "n/a",
                            result.generatedTokens?.toString() ?: "n/a",
                            result.decodeSeconds?.let { String.format(Locale.US, "%.2f", it) } ?: "n/a",
                            result.wallSeconds,
                        )
                    )
                    transcript.append(
                        "  Arithmetic spot-check: " +
                            (if (result.accuracyPassed) "PASS" else "REVIEW") +
                            " (model said: ${result.accuracyAnswer})\n\n"
                    )
                }

                val fastest = results.maxByOrNull { it.tokensPerSecond ?: 0f }
                if (fastest != null && fastest.tokensPerSecond != null) {
                    transcript.append(
                        "Fastest measured profile in this run: ${fastest.profile.name} " +
                            "(${String.format(Locale.US, "%.2f", fastest.tokensPerSecond)} tokens/sec).\n"
                    )
                    transcript.append(
                        "This is a recommendation from one run, not an automatic setting change. " +
                            "Repeat after the phone cools to check thermal consistency.\n\n"
                    )
                }
                transcript.append(
                    "Accuracy note: the arithmetic check is one small regression test, not proof of overall answer quality.\n\n"
                )
                renderTranscript()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                transcript.append("Benchmark failed: ")
                    .append(error.message ?: error.javaClass.simpleName)
                    .append("\n\n")
                renderTranscript("Check the model and available memory, then try again.")
            } catch (error: LinkageError) {
                transcript.append("Native benchmark runtime failed: ")
                    .append(error.message ?: error.javaClass.simpleName)
                    .append("\n\n")
                renderTranscript("The GPU/native runtime may be incompatible with this device.")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        runOnUiThread {
            requestInFlight = busy
            if (::buttonSend.isInitialized) buttonSend.isEnabled = !busy
            if (::buttonCpuBenchmark.isInitialized) buttonCpuBenchmark.isEnabled = !busy
            if (::buttonGpuBenchmark.isInitialized) buttonGpuBenchmark.isEnabled = !busy
            if (::editTextPrompt.isInitialized) editTextPrompt.isEnabled = !busy
        }
    }

    private fun renderTranscript(status: String? = null) {
        val content = buildString {
            append(transcript)
            if (!status.isNullOrBlank()) {
                if (isNotEmpty()) append("\n")
                append(status)
            }
        }
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                textViewResponse.text = content
                responseScroll.post { responseScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))

    override fun onDestroy() {
        if (::edge.isInitialized) runCatching { edge.close() }
        super.onDestroy()
    }
}
