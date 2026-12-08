package com.lirix.app.feature.lrchub

import com.lirix.app.lrchub.LrcHubClient
import com.lirix.app.lrchub.LrcHubHttpRequest
import com.lirix.app.lrchub.LrcHubHttpResponse
import com.lirix.app.lrchub.LrcHubTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext

/**
 * Network for LRC Hub (contract lrc_hub_api_v1.md): https only, no redirects, no cookies or caches,
 * [LrcHubClient.TIMEOUT_MS] for the whole exchange and at most [LrcHubClient.MAX_RESPONSE_BYTES] read.
 * Created only when the hub is switched on with an allowed address.
 */
class LrcHubHttpTransport : LrcHubTransport {
    override suspend fun execute(request: LrcHubHttpRequest): LrcHubHttpResponse {
        val uri = runCatching { URI(request.url) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) return LrcHubHttpResponse.Unreachable
        if (request.method != "GET" && request.method != "POST") return LrcHubHttpResponse.Unreachable
        return withTimeoutOrNull(LrcHubClient.TIMEOUT_MS) {
            withContext(Dispatchers.IO) { exchange(uri, request) }
        } ?: LrcHubHttpResponse.Unreachable
    }

    private suspend fun exchange(uri: URI, request: LrcHubHttpRequest): LrcHubHttpResponse {
        val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = LrcHubClient.TIMEOUT_MS.toInt()
            readTimeout = LrcHubClient.TIMEOUT_MS.toInt()
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("User-Agent", "Lirix LRC hub")
            request.headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        // Timeout or cancellation closes the socket instead of waiting for it.
        val cancelHandle = coroutineContext.job.invokeOnCompletion { connection.disconnect() }
        return try {
            request.body?.let { body ->
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val retryAfter = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.takeIf { it in 0..86_400 }
            if (connection.contentLengthLong > LrcHubClient.MAX_RESPONSE_BYTES) return LrcHubHttpResponse.TooLarge
            val stream: InputStream? = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readBounded(it, LrcHubClient.MAX_RESPONSE_BYTES) } ?: if (stream == null) ByteArray(0) else null
            if (body == null) LrcHubHttpResponse.TooLarge else LrcHubHttpResponse.Received(code, body, retryAfter)
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            LrcHubHttpResponse.Unreachable
        } finally {
            cancelHandle.dispose()
            connection.disconnect()
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
