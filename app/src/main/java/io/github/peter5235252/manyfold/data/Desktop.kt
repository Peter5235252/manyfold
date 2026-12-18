package io.github.peter5235252.manyfold.data

import android.annotation.SuppressLint
import androidx.compose.runtime.Immutable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class DesktopException(message: String) : Exception(message)

@Immutable
data class DesktopPairingPayload(
    val name: String,
    val urls: List<String>,
    val pairingToken: String,
    val fingerprint: String,
)

@Immutable
data class DesktopPairing(
    val name: String,
    val urls: List<String>,
    val fingerprint: String,
    val deviceId: String,
    val token: String,
)

@Immutable
data class DesktopExecResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean,
    val durationMs: Long,
    val url: String,
)

/** Parses the QR/deep-link payload and the encrypted local pairing record. */
object DesktopPairingCodec {

    private const val MAX_RAW_CHARS = 8192
    private val FINGERPRINT_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun parse(raw: String): DesktopPairingPayload {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_RAW_CHARS) {
            throw DesktopException("Invalid pairing code.")
        }
        val jsonText = when {
            trimmed.startsWith("manyfold://pair", ignoreCase = true) -> decodeLink(trimmed)
            trimmed.startsWith("{") -> trimmed
            else -> throw DesktopException("This QR code is not a Manyfold pairing code.")
        }
        val json = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: throw DesktopException("This QR code is not a Manyfold pairing code.")
        if (json.optInt("v", 0) != 1) throw DesktopException("Unsupported pairing code version.")

        val name = json.optText("name").trim().ifBlank { "Desktop" }.take(64)
        val token = json.optText("pt")
        if (token.length !in 16..256) throw DesktopException("Pairing code is incomplete.")
        val fingerprint = json.optText("fp").trim().lowercase()
        if (!FINGERPRINT_REGEX.matches(fingerprint)) throw DesktopException("Pairing code has an invalid certificate fingerprint.")

        val urlsArray = json.optJSONArray("urls") ?: throw DesktopException("Pairing code has no desktop address.")
        val urls = LinkedHashSet<String>()
        for (i in 0 until minOf(urlsArray.length(), 4)) {
            val url = normalizeUrl(if (urlsArray.isNull(i)) "" else urlsArray.optString(i))
            if (url != null) urls += url
        }
        if (urls.isEmpty()) throw DesktopException("Pairing code has no usable HTTPS address.")
        return DesktopPairingPayload(name, urls.toList(), token, fingerprint)
    }

    fun encodeStored(pairing: DesktopPairing): String = JSONObject()
        .put("name", pairing.name)
        .put("urls", JSONArray(pairing.urls))
        .put("fp", pairing.fingerprint)
        .put("device_id", pairing.deviceId)
        .put("token", pairing.token)
        .toString()

    fun parseStored(raw: String): DesktopPairing? = runCatching {
        val json = JSONObject(raw)
        val urlsArray = json.optJSONArray("urls") ?: return null
        val urls = LinkedHashSet<String>()
        for (i in 0 until minOf(urlsArray.length(), 4)) {
            normalizeUrl(if (urlsArray.isNull(i)) "" else urlsArray.optString(i))?.let { urls += it }
        }
        val fingerprint = json.optText("fp").lowercase()
        val token = json.optText("token")
        val deviceId = json.optText("device_id")
        if (urls.isEmpty() || !FINGERPRINT_REGEX.matches(fingerprint) || token.isBlank() || deviceId.isBlank()) {
            return null
        }
        DesktopPairing(
            name = json.optText("name").ifBlank { "Desktop" },
            urls = urls.toList(),
            fingerprint = fingerprint,
            deviceId = deviceId,
            token = token,
        )
    }.getOrNull()

    private fun decodeLink(link: String): String {
        val uri = runCatching { URI(link) }.getOrNull()
            ?: throw DesktopException("Invalid pairing link.")
        if (!uri.scheme.equals("manyfold", ignoreCase = true) || !uri.host.equals("pair", ignoreCase = true)) {
            throw DesktopException("Invalid pairing link.")
        }
        val encoded = uri.rawQuery.orEmpty()
            .split('&')
            .firstOrNull { it.startsWith("d=") }
            ?.substring(2)
            ?.takeIf { it.isNotBlank() }
            ?: throw DesktopException("Pairing link has no data.")
        if (encoded.length > 6000) throw DesktopException("Pairing link is too long.")
        return runCatching {
            val decoded = URLDecoder.decode(encoded, "UTF-8")
            String(Base64.getUrlDecoder().decode(decoded), Charsets.UTF_8)
        }.getOrElse { throw DesktopException("Pairing link is malformed.") }
    }

    private fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.length !in 8..300) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return trimmed
    }
}

/**
 * HTTPS client for the Manyfold Desktop Bridge. Every request pins the exact
 * leaf certificate fingerprint that was delivered in the pairing QR. Because
 * that fingerprint authenticates the desktop, hostname verification is not
 * needed and the pairing keeps working when the LAN or Tailscale IP changes.
 */
object DesktopClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun pair(payload: DesktopPairingPayload, deviceName: String): DesktopPairing {
        for (url in payload.urls) {
            try {
                return pairAt(url, payload, deviceName)
            } catch (http: DesktopHttpException) {
                throw DesktopException(http.message ?: "Pairing was rejected.")
            } catch (_: DesktopException) {
                throw DesktopException("Pairing was rejected.")
            } catch (_: Exception) {
                // Try the next address (LAN then Tailscale).
            }
        }
        throw DesktopException("Could not reach ${payload.name}. Is the agent running?")
    }

    fun exec(pairing: DesktopPairing, command: String, timeoutSeconds: Int = 60): DesktopExecResult {
        for (url in pairing.urls) {
            try {
                return execAt(url, pairing, command, timeoutSeconds)
            } catch (http: DesktopHttpException) {
                throw DesktopException(http.message ?: "The desktop rejected the command.")
            } catch (_: DesktopException) {
                throw DesktopException("The desktop rejected the command.")
            } catch (_: Exception) {
                // Try the next address.
            }
        }
        throw DesktopException("Could not reach ${pairing.name}. Is the agent running?")
    }

    fun health(pairing: DesktopPairing) {
        for (url in pairing.urls) {
            try {
                val client = pinnedClient(pairing.fingerprint, connectSec = 4, readSec = 6, callSec = 10)
                val request = Request.Builder()
                    .url(url + "/v1/health")
                    .header("Authorization", "Bearer ${pairing.token}")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw DesktopHttpException(errorMessage(response, "Desktop health check failed."), response.code)
                    }
                    val json = parseJson(response.body.string())
                        ?: throw DesktopHttpException("Unexpected response from desktop.", 0)
                    if (!json.optBoolean("ok", false)) {
                        throw DesktopHttpException("Desktop health check failed.", 0)
                    }
                    return
                }
            } catch (http: DesktopHttpException) {
                throw DesktopException(http.message ?: "Desktop health check failed.")
            } catch (_: Exception) {
                // Try the next address.
            }
        }
        throw DesktopException("Could not reach ${pairing.name}. Is the agent running?")
    }

    private fun pairAt(url: String, payload: DesktopPairingPayload, deviceName: String): DesktopPairing {
        val client = pinnedClient(payload.fingerprint, connectSec = 4, readSec = 8, callSec = 12)
        val body = JSONObject()
            .put("pairing_token", payload.pairingToken)
            .put("device_name", deviceName.take(64))
        val request = Request.Builder()
            .url(url + "/v1/pair")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DesktopHttpException(errorMessage(response, "Pairing failed (HTTP ${response.code})."), response.code)
            }
            val json = parseJson(response.body.string())
                ?: throw DesktopHttpException("Unexpected response from desktop.", 0)
            val token = json.optText("token")
            val deviceId = json.optText("device_id")
            if (token.length < 20 || deviceId.isBlank()) {
                throw DesktopHttpException("Desktop returned an incomplete pairing.", 0)
            }
            val neighbors = (listOf(url) + payload.urls.filterNot { it == url }).distinct()
            return DesktopPairing(
                name = json.optText("desktop_name").trim().ifBlank { payload.name }.take(64),
                urls = neighbors,
                fingerprint = payload.fingerprint,
                deviceId = deviceId,
                token = token,
            )
        }
    }

    private fun execAt(
        url: String,
        pairing: DesktopPairing,
        command: String,
        timeoutSeconds: Int,
    ): DesktopExecResult {
        val timeout = timeoutSeconds.coerceIn(1, 300)
        val client = pinnedClient(pairing.fingerprint, connectSec = 5, readSec = timeout + 10, callSec = timeout + 15)
        val body = JSONObject().put("command", command).put("timeout", timeout)
        val request = Request.Builder()
            .url(url + "/v1/exec")
            .header("Authorization", "Bearer ${pairing.token}")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val fallback = if (response.code == 401) {
                    "Desktop access was revoked. Pair again."
                } else {
                    "The desktop rejected the command (HTTP ${response.code})."
                }
                throw DesktopHttpException(errorMessage(response, fallback), response.code)
            }
            val json = parseJson(response.body.string())
                ?: throw DesktopHttpException("Unexpected response from desktop.", 0)
            val stdout = json.optText("stdout")
            val stderr = json.optText("stderr")
            val timedOut = json.optBoolean("timed_out", false)
            val combined = buildString {
                if (stdout.isNotBlank()) append(stdout.trimEnd())
                if (stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(stderr.trimEnd())
                }
                if (timedOut) {
                    if (isNotEmpty()) append('\n')
                    append("[timed out]")
                }
                if (isEmpty()) append("(no output)")
            }
            return DesktopExecResult(
                exitCode = json.optInt("exit_code", if (timedOut) 124 else 1),
                output = clipOutput(combined, 6000),
                timedOut = timedOut,
                durationMs = json.optLong("duration_ms", 0L),
                url = url,
            )
        }
    }

    // Lint cannot see that this trust manager performs exact SHA-256 leaf
    // certificate pinning against the fingerprint delivered in the pairing QR.
    @SuppressLint("CustomX509TrustManager")
    private fun pinnedClient(
        fingerprint: String,
        connectSec: Int,
        readSec: Int,
        callSec: Int,
    ): OkHttpClient {
        val expected = hexToBytes(fingerprint)
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not used.")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("Missing server certificate.")
                val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(actual, expected)) {
                    throw CertificateException("Desktop certificate does not match the pairing QR.")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), null)
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true } // identity is the fingerprint pinned above
            .connectTimeout(connectSec.toLong(), TimeUnit.SECONDS)
            .readTimeout(readSec.toLong(), TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(callSec.toLong(), TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun hexToBytes(hex: String): ByteArray {
        if (!Regex("^[0-9a-fA-F]{64}$").matches(hex)) throw IllegalArgumentException("Invalid fingerprint")
        return ByteArray(32) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun parseJson(text: String): JSONObject? = runCatching { JSONObject(text) }.getOrNull()

    private fun errorMessage(response: okhttp3.Response, fallback: String): String {
        val raw = runCatching { response.body.string() }.getOrDefault("")
        val message = runCatching { JSONObject(raw).optText("error") }.getOrNull()
        return message?.takeIf { it.isNotBlank() }?.take(160) ?: fallback
    }

    internal fun clipOutput(text: String, limit: Int): String {
        if (text.length <= limit) return text
        val marker = "\n…\n"
        val keep = (limit - marker.length).coerceAtLeast(0)
        val head = keep * 2 / 3
        val tail = keep - head
        return text.take(head) + marker + (if (tail > 0) text.takeLast(tail) else "")
    }

    private class DesktopHttpException(message: String, val status: Int) : Exception(message)
}
