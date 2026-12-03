package com.mikweb.healthchecksync.data

import com.mikweb.healthchecksync.BuildConfig
import com.mikweb.healthchecksync.core.HttpErrors
import com.mikweb.healthchecksync.core.SyncErrorCode
import com.mikweb.healthchecksync.core.SyncException
import com.mikweb.healthchecksync.core.UrlPolicy
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.SSLException

data class ApiResponse(val status: Int, val body: JSONObject?, val raw: String) {
    val ok get() = status in 200..299 && body?.optBoolean("ok", true) != false
    val received get() = body?.optInt("received", 0) ?: 0
}

/** The only network code of the app: talks to the user's own Nextcloud, nothing else. */
class ApiClient(private val server: String, private val token: String, private val unsafeLan: Boolean) {
    private val base get() = "$server/apps/healthcheck/api/ingest"
    private val userAgent = "HealthCheckSync/${BuildConfig.VERSION_NAME.removeSuffix("-debug")}"

    /** GET /ingest/ping: verifies server and token without sending data. */
    fun ping(): ApiResponse = call("$base/ping", "GET", null)

    /** POST /ingest with a contract v1 body. Throws [SyncException] for network problems and HTTP errors. */
    fun post(json: JSONObject): ApiResponse {
        val r = call(base, "POST", json.toString())
        if (!r.ok) throw SyncException(HttpErrors.fromResponse(r.status, r.body?.optString("error")), "HTTP ${r.status} ${r.body?.optString("error").orEmpty()} ${r.body?.optString("detail").orEmpty()}".trim())
        return r
    }

    private fun call(url: String, method: String, body: String?): ApiResponse {
        val (norm, _) = UrlPolicy.normalize(server, unsafeLan, BuildConfig.DEBUG)
        if (norm == null) throw SyncException(SyncErrorCode.UNSAFE_URL, server)
        val c = try { URL(url).openConnection() as HttpURLConnection } catch (e: IOException) { throw SyncException(SyncErrorCode.NETWORK, e.message ?: "", e) }
        try {
            c.requestMethod = method
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = false // a redirect to http would leak the token
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            if (status in 300..399) throw SyncException(SyncErrorCode.OTHER, "HTTP $status redirect to ${c.getHeaderField("Location")}: use the final https address of your Nextcloud")
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            return ApiResponse(status, json, raw.take(500))
        } catch (e: SyncException) {
            throw e
        } catch (e: SSLException) {
            throw SyncException(SyncErrorCode.TLS, e.message ?: "", e)
        } catch (e: SocketTimeoutException) {
            throw SyncException(SyncErrorCode.NETWORK, "timeout", e)
        } catch (e: IOException) {
            throw SyncException(SyncErrorCode.NETWORK, e.message ?: e.javaClass.simpleName, e)
        } finally {
            c.disconnect()
        }
    }
}
