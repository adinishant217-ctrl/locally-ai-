package com.example.bitnetagent

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Installs model files already packaged under app/src/main/assets/models.
 * Copies are staged and atomically renamed so a partial install is never treated as valid.
 */
object BundledModelInstaller {
    fun installIfBundled(context: Context, id: AssistantModelId): File? {
        val target = AssistantModelCatalog.file(context, id)
        if (AssistantModelCatalog.isInstalled(context, id)) return target

        val descriptor = AssistantModelCatalog.descriptor(id)
        val temporary = File(target.parentFile, "${target.name}.installing")
        return try {
            target.parentFile?.mkdirs()
            context.assets.open(descriptor.assetPath).use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output, bufferSize = 1024 * 1024)
                    output.fd.sync()
                }
            }
            if (temporary.length() < MINIMUM_MODEL_BYTES) {
                temporary.delete()
                return null
            }
            if (target.exists() && !target.delete()) {
                temporary.delete()
                return null
            }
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

    private const val MINIMUM_MODEL_BYTES = 16L * 1024L * 1024L
}
