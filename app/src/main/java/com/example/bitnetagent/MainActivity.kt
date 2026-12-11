package com.example.bitnetagent

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.aatricks.llmedge.LLMEdge
import io.aatricks.llmedge.model.ModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var editTextPrompt: EditText
    private lateinit var buttonSend: Button
    private lateinit var textViewResponse: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        editTextPrompt = findViewById(R.id.editTextPrompt)
        buttonSend = findViewById(R.id.buttonSend)
        textViewResponse = findViewById(R.id.textViewResponse)

        val edge = LLMEdge.create(applicationContext, lifecycleScope)

        buttonSend.setOnClickListener {
            val prompt = editTextPrompt.text.toString().trim()
            if (prompt.isEmpty()) return@setOnClickListener

            buttonSend.isEnabled = false
            textViewResponse.text = "Preparing BitNet… The first run may download the model (about 1 GB)."

            lifecycleScope.launch {
                try {
                    val response = withContext(Dispatchers.IO) {
                        edge.text.generate(
                            prompt = prompt,
                            model = ModelSpec.huggingFace(
                                repoId = "microsoft/bitnet-b1.58-2B-4T-gguf",
                                filename = "ggml-model-i2_s.gguf"
                            )
                        )
                    }
                    textViewResponse.text = response
                } catch (error: Exception) {
                    val detail = error.message ?: error.javaClass.simpleName
                    textViewResponse.text =
                        "BitNet could not generate a response.\n\n$detail\n\n" +
                        "Check your internet connection for the first model download, " +
                        "available storage, and app memory, then try again."
                } finally {
                    buttonSend.isEnabled = true
                }
            }
        }
    }
}
