package com.example.bitnetagent

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceResourcePolicyTest {
    @Test
    fun normalDeviceUsesFastMeasuredCpuProfile() {
        val profile = DeviceResourcePolicy.select(
            thermalStatus = PowerManager.THERMAL_STATUS_NONE,
            lowMemory = false,
            availableBytes = 4L * 1024L * 1024L * 1024L,
            totalBytes = 8L * 1024L * 1024L * 1024L,
        )

        assertEquals(DeviceResourcePolicy.Tier.NORMAL, profile.tier)
        assertEquals(1536L, profile.contextTokens)
        assertEquals(4, profile.promptThreads)
        assertEquals(2, profile.generationThreads)
        assertEquals(256, profile.microBatch)
    }

    @Test
    fun warmDeviceReducesInferenceWorkload() {
        val profile = DeviceResourcePolicy.select(
            thermalStatus = PowerManager.THERMAL_STATUS_MODERATE,
            lowMemory = false,
            availableBytes = 3L * 1024L * 1024L * 1024L,
            totalBytes = 8L * 1024L * 1024L * 1024L,
        )

        assertEquals(DeviceResourcePolicy.Tier.WARM, profile.tier)
        assertEquals(1024L, profile.contextTokens)
        assertEquals(3, profile.promptThreads)
        assertEquals(128, profile.microBatch)
    }

    @Test
    fun hotOrLowMemoryDeviceUsesSmallestProfile() {
        val profile = DeviceResourcePolicy.select(
            thermalStatus = PowerManager.THERMAL_STATUS_SEVERE,
            lowMemory = false,
            availableBytes = 2L * 1024L * 1024L * 1024L,
            totalBytes = 8L * 1024L * 1024L * 1024L,
        )

        assertEquals(DeviceResourcePolicy.Tier.HOT, profile.tier)
        assertEquals(768L, profile.contextTokens)
        assertEquals(2, profile.promptThreads)
        assertEquals(1, profile.generationThreads)
        assertEquals(64, profile.microBatch)
    }

    @Test
    fun lowMemorySignalOverridesCoolThermalStatus() {
        val profile = DeviceResourcePolicy.select(
            thermalStatus = PowerManager.THERMAL_STATUS_NONE,
            lowMemory = true,
            availableBytes = 3L * 1024L * 1024L * 1024L,
            totalBytes = 8L * 1024L * 1024L * 1024L,
        )

        assertEquals(DeviceResourcePolicy.Tier.HOT, profile.tier)
    }
}
