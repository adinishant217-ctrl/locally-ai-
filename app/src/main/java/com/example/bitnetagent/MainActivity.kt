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
import io.aatricks.llmedge.text.ChatSession
import io.aatricks.llmedge.text.ConversationWindow
import io.aatricks.llmedge.text.TextModelOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        editTextPrompt = findViewById(R.id.editTextPrompt)
        buttonSend = findViewById(R.id.buttonSend)
        textViewResponse = findViewById(R.id.textViewResponse)
        responseScroll = findViewById(R.id.responseScroll)

        edge = LLMEdge.create(applicationContext, lifecycleScope)
        chatSession = edge.text.session(
            model = ModelPresets.bitnet,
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

        textViewResponse.text =
            "Your conversations run locally with Microsoft BitNet.\n\n" +
            "The first message downloads the model (approximately 988 MB). " +
            "Keep this app open and connected to the internet until setup finishes. " +
            "After that, chat works offline."
        buttonSend.setOnClickListener { sendMessage() }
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
                    renderTranscript("Checking model files…")
                    edge.models.prefetch(ModelPresets.bitnet) { progress ->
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
                    renderTranscript("Loading BitNet into memory…")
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
                    if (modelPrepared) "You can try again." else
                        "Setup did not finish. Check your connection and free storage, then retry."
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
