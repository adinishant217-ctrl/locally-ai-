package com.example.bitnetagent

import android.content.Context
import io.aatricks.llmedge.model.ModelPresets
import io.aatricks.llmedge.model.ModelSpec
import java.io.File

/**
 * Single source of truth for the local model set.
 *
 * Model files are resolved from app-private storage. The build pipeline can populate this
 * directory from bundled APK assets; a model is never silently downloaded by this catalog.
 */
enum class AssistantModelId {
    BITNET_REASONING,
    SMALL_WRITER,
    CODER,
    SEARCH_HELPER,
}

data class AssistantModelDescriptor(
    val id: AssistantModelId,
    val displayName: String,
    val fileName: String,
    val relativeDirectory: String,
    val purpose: String,
    val approximateBytes: Long,
    val license: String,
    val huggingFaceRepo: String,
    val huggingFaceFile: String,
    val assetPath: String,
)

object AssistantModelCatalog {
    val all: List<AssistantModelDescriptor> = listOf(
        AssistantModelDescriptor(
            id = AssistantModelId.BITNET_REASONING,
            displayName = "BitNet b1.58 2B4T",
            fileName = "bitnet1582b4t-iq2_bn.gguf",
            relativeDirectory = "hf-models/tdh111_bitnet-b1.58-2B-4T-GGUF/main",
            purpose = "Complex reasoning and general conversation",
            approximateBytes = 988L * 1024L * 1024L,
            license = "Check upstream model card",
            huggingFaceRepo = "tdh111/bitnet-b1.58-2B-4T-GGUF",
            huggingFaceFile = "bitnet1582b4t-iq2_bn.gguf",
            assetPath = "models/bitnet1582b4t-iq2_bn.gguf",
        ),
        AssistantModelDescriptor(
            id = AssistantModelId.SMALL_WRITER,
            displayName = "SmolLM2 360M Instruct",
            fileName = "SmolLM2-360M-Instruct-Q2_K.gguf",
            relativeDirectory = "assistant-models/smollm2",
            purpose = "Short messages, rewriting and everyday writing",
            approximateBytes = 219L * 1024L * 1024L,
            license = "Apache-2.0",
            huggingFaceRepo = "tensorblock/SmolLM2-360M-Instruct-GGUF",
            huggingFaceFile = "SmolLM2-360M-Instruct-Q2_K.gguf",
            assetPath = "models/SmolLM2-360M-Instruct-Q2_K.gguf",
        ),
        AssistantModelDescriptor(
            id = AssistantModelId.CODER,
            displayName = "Qwen2.5-Coder 0.5B Instruct",
            fileName = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            relativeDirectory = "assistant-models/qwen-coder",
            purpose = "Small code generation, explanation and fixes",
            approximateBytes = 491L * 1024L * 1024L,
            license = "Apache-2.0",
            huggingFaceRepo = "Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF",
            huggingFaceFile = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            assetPath = "models/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
        ),
        AssistantModelDescriptor(
            id = AssistantModelId.SEARCH_HELPER,
            displayName = "Qwen3 0.6B",
            fileName = "Qwen3-0.6B-Q2_K.gguf",
            relativeDirectory = "assistant-models/qwen3",
            purpose = "Search query preparation and retrieved-result summarization",
            approximateBytes = 347L * 1024L * 1024L,
            license = "Apache-2.0",
            huggingFaceRepo = "tensorblock/Qwen_Qwen3-0.6B-GGUF",
            huggingFaceFile = "Qwen3-0.6B-Q2_K.gguf",
            assetPath = "models/Qwen3-0.6B-Q2_K.gguf",
        ),
    )

    fun descriptor(id: AssistantModelId): AssistantModelDescriptor =
        all.first { it.id == id }

    fun file(context: Context, id: AssistantModelId): File {
        val descriptor = descriptor(id)
        if (id == AssistantModelId.BITNET_REASONING) {
            val legacy = File(
                context.filesDir,
                "hf-models/tdh111_bitnet-b1.58-2B-4T-GGUF/main/bitnet1582b4t-iq2_bn.gguf"
            )
            if (legacy.isFile && legacy.length() > MINIMUM_MODEL_BYTES) return legacy
        }
        return File(context.filesDir, "${descriptor.relativeDirectory}/${descriptor.fileName}")
    }

    fun isInstalled(context: Context, id: AssistantModelId): Boolean {
        val file = file(context, id)
        return file.isFile && file.canRead() && file.length() > MINIMUM_MODEL_BYTES
    }

    fun modelSpec(context: Context, id: AssistantModelId): ModelSpec {
        val file = file(context, id)
        require(isInstalled(context, id)) {
            "${descriptor(id).displayName} is not installed at ${file.absolutePath}"
        }
        return if (id == AssistantModelId.BITNET_REASONING) {
            // BitNet's upstream GGUF chat-template metadata is incorrect; llmedge's preset
            // supplies the canonical template required for correct inference.
            ModelSpec.localFile(file, ModelPresets.bitnet.hints)
        } else {
            // Other GGUFs carry their own model metadata/chat template.
            ModelSpec.localFile(file)
        }
    }

    private const val MINIMUM_MODEL_BYTES = 16L * 1024L * 1024L
}
