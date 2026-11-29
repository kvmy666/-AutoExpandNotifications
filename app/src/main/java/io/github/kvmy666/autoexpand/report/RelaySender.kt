package io.github.kvmy666.autoexpand.report

import android.net.Network
import io.github.kvmy666.autoexpand.BuildConfig
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

enum class RelayOutcome { SENT, NOT_CONFIGURED, FAILED }

data class RelaySend(val outcome: RelayOutcome, val ticket: String = "", val reason: String = "")

/**
 * Relay-only delivery, exactly like Duo: the APK never carries a bot token.
 *
 * `RELAY_URL` and `RELAY_KEY` are BuildConfig placeholders read from Gradle properties; both are
 * empty in the committed tree. An empty configuration is a reported FAILED with the reason
 * `relay-not-configured`, never a silent no-op. The shared key is a noise filter, not a secret.
 *
 * [network] is the Network WorkManager/JobScheduler granted the running job
 * (`WorkerParameters.getNetwork()`). Opening the connection on it keeps the request on the network
 * the system selected for this background job instead of the app's blocked default network — the
 * REPORT2 `UnknownHostException` under netd `effective=APP_BACKGROUND`. A manual report passes
 * null and keeps the old foreground path.
 */
object RelaySender {

    fun configured(): Boolean =
        BuildConfig.RELAY_URL.isNotBlank() && BuildConfig.RELAY_KEY.isNotBlank()

    fun send(file: File, caption: String, network: Network? = null): RelaySend {
        if (!configured()) {
            return RelaySend(RelayOutcome.NOT_CONFIGURED, reason = "relay-not-configured")
        }
        return try {
            post(file, caption, network)
        } catch (t: Throwable) {
            RelaySend(RelayOutcome.FAILED, reason = t.javaClass.simpleName)
        }
    }

    private fun post(file: File, caption: String, network: Network?): RelaySend {
        val boundary = "----ae" + UUID.randomUUID().toString().replace("-", "")
        val url = URL(BuildConfig.RELAY_URL)
        val connection = network?.openConnection(url) ?: url.openConnection()
        val conn = (connection as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("X-AutoExpand-Key", BuildConfig.RELAY_KEY)
        }
        try {
            conn.outputStream.use { out ->
                field(out, boundary, "caption", caption)
                filePart(out, boundary, "document", file)
                out.write("--$boundary--\r\n".toByteArray())
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return RelaySend(RelayOutcome.FAILED, reason = "http-$code")
            }
            val ticket = Regex("\"ticket\"\\s*:\\s*\"([^\"]+)\"").find(body)
                ?.groupValues?.get(1).orEmpty()
            return RelaySend(RelayOutcome.SENT, ticket)
        } finally {
            conn.disconnect()
        }
    }

    private fun field(out: OutputStream, boundary: String, name: String, value: String) {
        out.write("--$boundary\r\n".toByteArray())
        out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
        out.write(value.toByteArray())
        out.write("\r\n".toByteArray())
    }

    private fun filePart(out: OutputStream, boundary: String, name: String, file: File) {
        out.write("--$boundary\r\n".toByteArray())
        out.write(
            "Content-Disposition: form-data; name=\"$name\"; filename=\"${file.name}\"\r\n"
                .toByteArray()
        )
        out.write("Content-Type: application/zip\r\n\r\n".toByteArray())
        file.inputStream().use { it.copyTo(out) }
        out.write("\r\n".toByteArray())
    }
}
