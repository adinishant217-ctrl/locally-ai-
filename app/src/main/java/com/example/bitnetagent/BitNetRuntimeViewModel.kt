package com.example.bitnetagent

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.aatricks.llmedge.LLMEdge
import io.aatricks.llmedge.model.ModelPresets
import io.aatricks.llmedge.model.ModelSpec
import io.aatricks.llmedge.text.ChatSession
import io.aatricks.llmedge.text.ConversationWindow
import io.aatricks.llmedge.text.TextModelOptions
import io.aatricks.llmedge.text.TextStreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Owns the native BitNet runtime beyond an Activity instance.
 *
 * The ViewModel keeps the prepared session across configuration changes. Android can still
 * reclaim the process; the model file remains in app storage and can be loaded again offline.
 */
class BitNetRuntimeViewModel(application: Application) : AndroidViewModel(application) {
    private val stateLock = Any()
    private val inferenceMutex = Mutex()

    private var edgeInstance: LLMEdge? = null
    private var preparedSession: ChatSession? = null
    private var activeModelId: AssistantModelId? = null
    private var preparation: Deferred<ChatSession>? = null

    @Volatile
    private var releaseAfterInference = false

    val edge: LLMEdge
        get() = synchronized(stateLock) {
            edgeInstance ?: createEdgeLocked()
        }

    val isPrepared: Boolean
        get() = synchronized(stateLock) { preparedSession != null }

    private fun createEdgeLocked(): LLMEdge {
        return LLMEdge.create(getApplication(), viewModelScope).also {
            edgeInstance = it
        }
    }

    private suspend fun preparedSession(
        modelFile: File,
        systemPrompt: String,
        modelId: AssistantModelId,
    ): ChatSession {
        val existing = synchronized(stateLock) {
            if (activeModelId == modelId) preparedSession else null
        }
        existing?.let { return it }

        // This runtime owns one native LLM session at a time. Switching specialists closes
        // the previous native runtime before allocating the next model.
        val mustSwitch = synchronized(stateLock) {
            preparedSession != null || (activeModelId != null && activeModelId != modelId)
        }
        if (mustSwitch) releaseNativeRuntime()

        val task = synchronized(stateLock) {
            preparedSession?.let { return it }
            preparation ?: viewModelScope.async(Dispatchers.IO) {
                val model = if (modelId == AssistantModelId.BITNET_REASONING) {
                    ModelSpec.localFile(modelFile, ModelPresets.bitnet.hints)
                } else {
                    ModelSpec.localFile(modelFile)
                }
                // Re-evaluate device conditions whenever a model session is created.
                // The normal profile uses the best stable CPU micro-batch measured on the A17;
                // warm/hot profiles trade some speed for lower heat and memory pressure.
                val budget = DeviceResourcePolicy.current(getApplication())
                val session = edge.text.session(
                    model = model,
                    memory = ConversationWindow(maxTurns = 3, maxTokens = 1000),
                    systemPrompt = systemPrompt,
                    options = TextModelOptions(
                        contextSize = budget.contextTokens,
                        numThreads = budget.promptThreads,
                        generationThreads = budget.generationThreads,
                        temperature = 0.7f,
                        useVulkan = false,
                        useFlashAttention = true,
                        nUbatch = budget.microBatch,
                    ),
                )
                session.prepare()
                synchronized(stateLock) {
                    preparedSession = session
                    activeModelId = modelId
                    preparation = null
                }
                session
            }.also { task ->
                preparation = task
                task.invokeOnCompletion { cause ->
                    if (cause != null) {
                        synchronized(stateLock) {
                            if (preparation === task) preparation = null
                        }
                    }
                }
            }
        }
        return task.await()
    }

    suspend fun prepareChatSession(
        modelFile: File,
        systemPrompt: String,
        modelId: AssistantModelId = AssistantModelId.BITNET_REASONING,
    ) {
        inferenceMutex.withLock {
            try {
                preparedSession(modelFile, systemPrompt, modelId)
            } finally {
                if (releaseAfterInference) releaseNativeRuntime()
            }
        }
    }

    suspend fun reply(
        modelFile: File,
        systemPrompt: String,
        message: String,
        maxTokens: Int,
        batchSize: Int,
        modelId: AssistantModelId = AssistantModelId.BITNET_REASONING,
    ): String = inferenceMutex.withLock {
        val session = preparedSession(modelFile, systemPrompt, modelId)
        try {
            session.reply(message, maxTokens = maxTokens, batchSize = batchSize)
        } finally {
            if (releaseAfterInference) releaseNativeRuntime()
        }
    }

    /** Free the active LLM before loading a memory-heavy secondary engine such as TTS. */
    suspend fun releaseForSecondaryWork() {
        inferenceMutex.withLock {
            releaseNativeRuntime()
        }
    }

    /** Stream output in small native batches so the UI can show the first words early. */
    fun streamReply(
        modelFile: File,
        systemPrompt: String,
        message: String,
        batchSize: Int = 1,
        modelId: AssistantModelId = AssistantModelId.BITNET_REASONING,
    ): Flow<TextStreamEvent> = flow {
        inferenceMutex.withLock {
            val session = preparedSession(modelFile, systemPrompt, modelId)
            try {
                session.stream(message, batchSize = batchSize).collect { event -> emit(event) }
            } finally {
                if (releaseAfterInference) releaseNativeRuntime()
            }
        }
    }

    /**
     * Keep the model warm during ordinary backgrounding. Release native weights only when
     * Android reports serious pressure; this gives other apps priority without unloading
     * BitNet every time the user briefly switches apps.
     */
    fun onTrimMemory(level: Int) {
        val severePressure =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (!severePressure) return

        releaseAfterInference = true
        if (inferenceMutex.tryLock()) {
            try {
                releaseNativeRuntime()
            } finally {
                inferenceMutex.unlock()
            }
        }
    }

    private fun releaseNativeRuntime() {
        val oldEdge = synchronized(stateLock) {
            preparedSession = null
            activeModelId = null
            preparation?.cancel(CancellationException("Released for Android memory pressure"))
            preparation = null
            edgeInstance.also { edgeInstance = null }
        }
        runCatching { oldEdge?.close() }
        releaseAfterInference = false
    }

    override fun onCleared() {
        releaseNativeRuntime()
        super.onCleared()
    }
}
