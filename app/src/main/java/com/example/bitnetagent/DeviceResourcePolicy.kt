package com.example.bitnetagent

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * Chooses conservative inference settings from live Android memory and thermal signals.
 * It never kills, force-stops, or changes the priority of other applications.
 */
object DeviceResourcePolicy {
    enum class Tier { NORMAL, WARM, HOT }

    data class InferenceProfile(
        val tier: Tier,
        val contextTokens: Long,
        val promptThreads: Int,
        val generationThreads: Int,
        val microBatch: Int,
    )

    fun current(context: Context): InferenceProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        return select(
            thermalStatus = thermalStatus,
            lowMemory = memory.lowMemory,
            availableBytes = memory.availMem,
            totalBytes = memory.totalMem,
        )
    }

    internal fun select(
        thermalStatus: Int,
        lowMemory: Boolean,
        availableBytes: Long,
        totalBytes: Long,
    ): InferenceProfile {
        val availableRatio = if (totalBytes > 0L) {
            availableBytes.toDouble() / totalBytes.toDouble()
        } else {
            0.0
        }

        return when {
            lowMemory || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE ||
                availableBytes < HOT_MEMORY_FLOOR_BYTES ->
                InferenceProfile(Tier.HOT, 768L, 2, 1, 64)

            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE ||
                availableBytes < WARM_MEMORY_FLOOR_BYTES || availableRatio < WARM_MEMORY_RATIO ->
                InferenceProfile(Tier.WARM, 1024L, 3, 2, 128)

            else -> InferenceProfile(Tier.NORMAL, 1536L, 4, 2, 256)
        }
    }

    private const val HOT_MEMORY_FLOOR_BYTES = 900L * 1024L * 1024L
    private const val WARM_MEMORY_FLOOR_BYTES = 1536L * 1024L * 1024L
    private const val WARM_MEMORY_RATIO = 0.20
}
