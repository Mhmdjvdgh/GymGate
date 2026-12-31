package ir.gyminfo.gymgate

import android.os.Build
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal HTTPS client for the GymGate Windows panel protocol documented in README.md.
 * Two endpoints are used:
 *  - POST {serverUrl}/api/gymgate/v1/pair
 *  - POST {serverUrl}/api/gymgate/v1/attendance
 *  - GET  {serverUrl}/api/gymgate/v1/health
 */
object WindowsApiClient {
    data class PairResult(val deviceToken: String, val gymName: String)

    class ApiException(message: String) : Exception(message)

    fun pair(
        serverUrl: String,
        pairingToken: String,
        deviceId: String,
        role: DeviceRole,
        lockerProtocolId: String?,
        requestedGymName: String
    ): PairResult {
        val body = JSONObject()
            .put("version", 1)
            .put("pairingToken", pairingToken)
            .put("deviceId", deviceId)
            .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("role", role.storageValue)
            .put("lockerProtocolId", lockerProtocolId ?: JSONObject.NULL)
        val json = request("POST", "$serverUrl/api/gymgate/v1/pair", null, body)
        val token = json.optString("deviceToken").ifBlank { json.optString("token") }.ifBlank { pairingToken }
        val gymName = json.optString("gymName").ifBlank { requestedGymName }
        return PairResult(token, gymName)
    }

    fun health(serverUrl: String, token: String): Boolean = try {
        request("GET", "$serverUrl/api/gymgate/v1/health", token, null)
        true
    } catch (_: Exception) {
        false
    }

    fun sendAttendance(
        serverUrl: String,
        token: String,
        config: DeviceConfig,
        event: AttendanceEventEntity
    ): Boolean {
        val body = JSONObject()
            .put("deviceId", config.deviceId)
            .put("memberId", event.memberId.toString())
            .put("memberName", event.memberName)
            .put("event", if (event.eventType == AttendanceEventEntity.EVENT_ENTRY) "entry" else "exit")
            .put("timestamp", event.timestamp)
            .put("similarity", event.similarity.toDouble())
        return try {
            val code = execute("POST", "$serverUrl/api/gymgate/v1/attendance", token, body, readBody = false)
            code in 200..299 || code == 409
        } catch (_: Exception) {
            false
        }
    }

    private fun request(method: String, url: String, token: String?, body: JSONObject?): JSONObject {
        val connection = open(method, url, token, body)
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use(BufferedReader::readText).orEmpty().trim()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                throw ApiException(
                    if (message.isNotBlank()) "پنل ویندوز پاسخ خطا داد ($code): $message"
                    else "پنل ویندوز پاسخ خطا داد (HTTP $code)."
                )
            }
            if (text.isBlank()) return JSONObject()
            return runCatching { JSONObject(text) }.getOrElse {
                throw ApiException("پاسخ پنل ویندوز قابل خواندن نیست.")
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("ارتباط با پنل ویندوز برقرار نشد: ${e.localizedMessage ?: "خطای شبکه"}")
        } finally {
            connection.disconnect()
        }
    }

    private fun execute(method: String, url: String, token: String?, body: JSONObject?, readBody: Boolean): Int {
        val connection = open(method, url, token, body)
        try {
            val code = connection.responseCode
            if (readBody) connection.inputStream.use { it.readBytes() }
            return code
        } finally {
            connection.disconnect()
        }
    }

    private fun open(method: String, url: String, token: String?, body: JSONObject?): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        return connection
    }
}
