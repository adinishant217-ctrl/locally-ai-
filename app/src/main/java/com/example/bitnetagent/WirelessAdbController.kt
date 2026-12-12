package com.example.bitnetagent

import android.content.Context
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.FileKeyProvider
import java.io.Closeable
import java.io.File

/**
 * In-app Android 11+ Wireless Debugging client.
 *
 * Pairing and connection use the phone's own loopback ADB daemon. This grants shell UID
 * permissions only after the user explicitly pairs the assistant in Developer Options.
 * It does not grant root, and all commands exposed here are fixed allowlisted diagnostics.
 */
class WirelessAdbController(context: Context) : Closeable {
    private val keyProvider = FileKeyProvider(File(context.filesDir, "assistant-adbkey"))
    private var client: AdbClient? = null

    suspend fun pairAndConnect(
        pairingPort: Int,
        pairingCode: String,
        connectionPort: Int,
        host: String = LOOPBACK_HOST,
    ): String {
        require(pairingPort in VALID_PORTS) { "Invalid ADB pairing port." }
        require(connectionPort in VALID_PORTS) { "Invalid ADB connection port." }
        require(pairingCode.matches(Regex("\\d{6}"))) { "Pairing code must contain six digits." }

        val pairing = AdbClient.pairTls(
            host = host,
            port = pairingPort,
            pairingCode = pairingCode,
            keyProvider = keyProvider,
        )
        check(pairing.isSuccess) { "Wireless ADB pairing was rejected by Android." }

        client?.close()
        client = AdbClient.connectTls(
            host = host,
            port = connectionPort,
            keyProvider = keyProvider,
            handshakeTimeoutMs = 15_000,
        )
        val device = client!!.shell("getprop ro.product.model").stdoutText.trim()
        check(device.isNotBlank()) { "ADB connected but device identification returned no result." }
        return device
    }

    suspend fun readDeviceModel(): String = runReadOnly("getprop ro.product.model")

    suspend fun readBatteryDiagnostics(): String =
        runReadOnly("dumpsys battery")

    suspend fun readMemoryDiagnostics(): String =
        runReadOnly("cat /proc/meminfo")

    suspend fun listThirdPartyPackages(): String =
        runReadOnly("pm list packages -3")

    private suspend fun runReadOnly(command: String): String {
        val active = checkNotNull(client) { "Wireless ADB is not connected." }
        val result = active.shell(command)
        check(result.isSuccess) { result.stderrText.ifBlank { "ADB command failed." } }
        return result.stdoutText.take(MAX_OUTPUT_CHARS)
    }

    fun isConnected(): Boolean = client != null

    override fun close() {
        runCatching { client?.close() }
        client = null
    }

    companion object {
        private const val LOOPBACK_HOST = "127.0.0.1"
        private const val MAX_OUTPUT_CHARS = 12_000
        private val VALID_PORTS = 1..65_535
    }
}
