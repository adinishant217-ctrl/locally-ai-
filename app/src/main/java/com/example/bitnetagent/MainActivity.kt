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
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var editTextPrompt: EditText
    private lateinit var buttonSend: Button
    private lateinit var textViewResponse: TextView
    private lateinit var responseScroll: ScrollView
    private lateinit var edge: LLMEdge
    private lateinit var chatSession: ChatSession
    private var modelPrepared = false
    private var requestInFlight = false
    private val transcript = StringBuilder()

    // llmedge's default HF cache layout:
    // filesDir/hf-models/<repo with slashes replaced by underscores>/<revision>/<filename>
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
        textViewResponse = findViewById(R.id.textViewResponse)
        responseScroll = findViewById(R.id.responseScroll)

        edge = LLMEdge.create(applicationContext, lifecycleScope)
        textViewResponse.text =
            "Your conversations run locally with Microsoft BitNet.\n\n" +
            "Checking for your downloaded model. Internet is only needed for the first download."
        buttonSend.setOnClickListener { sendMessage() }
    }

    private fun createLocalChatSession(modelFile: File) {
        // Keep the preset's BitNet chat template and capability hints while loading
        // through a local-file spec, which avoids any Hugging Face network lookup.
        val localModel = ModelSpec.localFile(modelFile, ModelPresets.bitnet.hints)
        chatSession = edge.text.session(
            model = localModel,
            memory = ConversationWindow(maxTurns = 3, maxTokens = 1000),
            systemPrompt = "You are a helpful, accurate offline phone assistant. " +
                "Be concise, answer naturally, and admit uncertainty. " +
                "You cannot access the internet or control phone apps yet.",
            options = TextModelOptions(
                contextSize = 1536L,
                numThreads = 4,
                generationThreads = 4,
                temperature = 0.7f,
                useVulkan = false
            )
        )
    }

    private suspend fun ensureLocalModel(): File {
        val cached = cachedBitNetFile()
        // Do not call prefetch/resolve if the downloaded GGUF already exists.
        // llmedge's HF resolver queries the Hub tree before it checks the file cache.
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

        requestInFlight = true
        buttonSend.isEnabled = false
        editTextPrompt.text.clear()
        transcript.append("You: ").append(message).append("\n\n")
        renderTranscript("Preparing BitNet…")

        lifecycleScope.launch {
            try {
                // Deterministic arithmetic is instant and does not require loading the LLM.
                val calculation = ArithmeticEvaluator.answerFor(message)
                if (calculation != null) {
                    transcript.append(calculation).append("\n\n")
                    renderTranscript()
                    return@launch
                }

                if (!modelPrepared) {
                    val modelFile = ensureLocalModel()
                    renderTranscript("Loading BitNet into memory…")
                    createLocalChatSession(modelFile)
                    chatSession.prepare()
                    modelPrepared = true
                }

                renderTranscript("BitNet is thinking…")
                val startedAt = SystemClock.elapsedRealtime()
                val answer = chatSession.reply(message, maxTokens = 128)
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
                requestInFlight = false
                buttonSend.isEnabled = true
            }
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
