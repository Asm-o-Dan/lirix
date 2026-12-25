package com.lirix.app.translations

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Client of the Lirix translation service (`.sdd/contracts/translate_api_v1.md`). Sends the words of
 * the lines and two language codes: no title, artist, account or device identifier.
 */
class OnlineTranslator(
    private val service: URI,
    private val open: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
) {
    @Serializable private class Request(val source: String?, val target: String, val lines: List<String>)
    @Serializable private class Response(val lines: List<String>)

    val version = "online-v1"

    init { require(service.scheme == "https" && service.rawUserInfo == null && service.rawQuery == null) { "The translation service needs HTTPS" } }

    /** Non-blank [lines] only; null for a line too long for the service. [permission] throws once the words may not leave any more. */
    suspend fun translate(lines: List<String>, source: String?, target: String, permission: () -> Unit = {}): List<String?> {
        val done = HashMap<String, String>()
        val batch = ArrayList<String>()
        suspend fun send() {
            if (batch.isEmpty()) return
            permission()
            val request = Request(source, target, batch.toList())
            val answer = detached { post(request) }
            batch.zip(answer).forEach { (line, translated) -> done[line] = translated }
            batch.clear()
        }
        for (line in lines.map(String::trim).distinct()) {
            require(line.isNotEmpty())
            if (line.length > MAX_LINE) continue
            if (batch.size == MAX_LINES || batch.sumOf { it.length } + line.length > MAX_CHARACTERS) send()
            batch += line
        }
        send()
        return lines.map { done[it.trim()] }
    }

    /** A cancelled caller goes on at once; a stalled connection ends by its own timeout. */
    private suspend fun <T> detached(work: () -> T): T {
        val running = CoroutineScope(Dispatchers.IO).async { runInterruptible { work() } }
        try { return running.await() } catch (e: CancellationException) { running.cancel(); throw e }
    }

    private fun post(request: Request): List<String> {
        val connection = open(service.resolve("/v1/translate"))
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("User-Agent", "Lirix")
            connection.outputStream.use { it.write(json.encodeToString(request).toByteArray(Charsets.UTF_8)) }
            check(connection.responseCode == 200) { "Translation service answered ${connection.responseCode}" }
            val body = connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    bytes.write(buffer, 0, count)
                    if (bytes.size() > MAX_ANSWER) throw IOException("Translation answer is too large")
                }
                bytes.toByteArray().toString(Charsets.UTF_8)
            }
            val lines = json.decodeFromString<Response>(body).lines
            check(lines.size == request.lines.size) { "Translation answer does not match the lines" }
            return lines.map { it.replace(LINE_BREAKS, " ").trim() }
        } finally { connection.disconnect() }
    }

    companion object {
        /** Address of the deployed service. Null until the owner releases it: the app then never offers it. */
        val SERVICE: URI? = null

        /** Smaller parts than the service takes, so that an answer is ready well before the timeout. */
        const val MAX_LINES = 80
        const val MAX_LINE = 500
        const val MAX_CHARACTERS = 5_000
        private const val MAX_ANSWER = 400_000
        private val LINE_BREAKS = Regex("[\\r\\n]+")
        private val json = Json { ignoreUnknownKeys = true }
    }
}
