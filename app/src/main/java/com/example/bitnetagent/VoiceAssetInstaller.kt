package com.example.bitnetagent

import android.content.Context
import java.io.File
import java.io.FileOutputStream

object VoiceAssetInstaller {
    fun installWhisperBase(context: Context): File? =
        install(
            context = context,
            assetPath = "models/ggml-base-q5_1.bin",
            relativePath = "voice-models/ggml-base-q5_1.bin",
            minimumBytes = 55_000_000L,
        )

    private fun install(
        context: Context,
        assetPath: String,
        relativePath: String,
        minimumBytes: Long,
    ): File? {
        val target = File(context.filesDir, relativePath)
        if (target.isFile && target.length() >= minimumBytes) return target

        val temporary = File(target.parentFile, "${target.name}.installing")
        return try {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output, bufferSize = 1024 * 1024)
                    output.fd.sync()
                }
            }
            if (temporary.length() < minimumBytes) {
                temporary.delete()
                return null
            }
            if (target.exists()) target.delete()
            if (!temporary.renameTo(target)) {
                temporary.delete()
                return null
            }
            target
        } catch (_: Exception) {
            temporary.delete()
            null
        }
    }
}
