package com.lirix.app.lrchub

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

/**
 * The cross-language vectors shared with the Worker tests (lrc-hub/test/golden.test.ts).
 * Expected values were written by hand or computed with coreutils sha256sum, not with Lirix code.
 */
object LrcHubGolden {
    private val file: File = listOf("../lrc-hub/test/golden/lrc_hub_golden_v1.json", "lrc-hub/test/golden/lrc_hub_golden_v1.json")
        .map(::File).firstOrNull { it.isFile } ?: error("lrc_hub_golden_v1.json not found from ${File(".").absolutePath}")

    val root: JsonObject = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject

    data class FingerprintVector(val artist: String, val title: String, val normArtist: String, val normTitle: String, val trackFp: String)

    val fingerprints: List<FingerprintVector> = root.getValue("fingerprints").jsonArray.map {
        val o = it.jsonObject
        fun s(key: String) = o.getValue(key).jsonPrimitive.content
        FingerprintVector(s("artist"), s("title"), s("normArtist"), s("normTitle"), s("trackFp"))
    }

    private val signature = root.getValue("signature").jsonObject
    fun sig(key: String): String = signature.getValue(key).jsonPrimitive.content
    val timestampSec: Long = signature.getValue("timestampSec").jsonPrimitive.long

    private val lrc = root.getValue("lrc").jsonObject
    fun lrc(key: String): String = lrc.getValue(key).jsonPrimitive.content
}
