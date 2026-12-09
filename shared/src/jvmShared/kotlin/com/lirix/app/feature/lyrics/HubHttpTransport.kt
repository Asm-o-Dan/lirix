package com.lirix.app.feature.lyrics

import com.lirix.app.rules.HubResponse
import com.lirix.app.rules.HubTransport
import com.lirix.app.rules.RulesHubClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext

/**
 * Network for the rules hub (spec rules_hub_v1.md §4.2). Plain GET over https, no cookies, no
 * redirects (the catalogue does not need them, and the client would refuse another address
 * anyway), a byte ceiling per file and [RulesHubClient.TIMEOUT_MS] for the whole answer.
 * Created only by the hub screen, so nothing reaches GitHub until the user opens it (A1).
 */
class HubHttpTransport : HubTransport {
    override suspend fun get(url: String, maxBytes: Int): HubResponse {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", ignoreCase = true)) return HubResponse.Unreachable
        return withTimeoutOrNull(RulesHubClient.TIMEOUT_MS) {
            withContext(Dispatchers.IO) { request(uri, maxBytes) }
        } ?: HubResponse.Unreachable
    }

    private suspend fun request(uri: URI, maxBytes: Int): HubResponse {
        val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = RulesHubClient.TIMEOUT_MS.toInt()
            readTimeout = RulesHubClient.TIMEOUT_MS.toInt()
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json, text/plain;q=0.9")
            setRequestProperty("User-Agent", "Lirix rules hub")
        }
        // Timeout or cancellation closes the socket instead of waiting for it.
        val cancelHandle = coroutineContext.job.invokeOnCompletion { connection.disconnect() }
        return try {
            val code = connection.responseCode
            when {
                code !in 200..299 -> HubResponse.HttpError(code)
                connection.contentLengthLong > maxBytes -> HubResponse.TooLarge
                else -> connection.inputStream.use { readBounded(it, maxBytes) }
                    ?.let { HubResponse.Body(it, connection.url.toString()) } ?: HubResponse.TooLarge
            }
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            HubResponse.Unreachable
        } finally {
            cancelHandle.dispose()
            connection.disconnect()
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray? {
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
