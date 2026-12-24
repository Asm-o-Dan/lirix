package com.lirix.app.translations.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads a SentencePiece unigram model and turns text into piece ids and back, following the
 * reference library: its own normalisation table, Viterbi segmentation and byte fallback.
 */
class SentencePieceTokenizer(model: ByteArray) {
    private class Piece(val text: String, val score: Float, val type: Int)

    private val pieces = ArrayList<Piece>()
    private val ids = HashMap<String, Int>()
    private val byteIds = IntArray(256) { -1 }
    private var charsMap = ByteArray(0)
    private var addDummyPrefix = true
    private var removeExtraWhitespace = true
    private var escapeWhitespace = true
    private var byteFallback = false
    private val normalizer: CharsMap?
    private val longestPiece: Int
    private val unknownScore: Float
    private val userDefinedScore: Float

    val unknownId: Int
    val endId: Int
    val size: Int get() = pieces.size

    init {
        ProtoReader(model).forEach { field, reader ->
            when (field) {
                1 -> pieces += readPiece(reader.message())
                2 -> reader.message().forEach { inner, value ->
                    when (inner) {
                        3 -> require(value.varint() == UNIGRAM) { "Only unigram SentencePiece models are supported" }
                        35 -> byteFallback = value.varint() != 0L
                    }
                }
                3 -> reader.message().forEach { inner, value ->
                    when (inner) {
                        2 -> charsMap = value.bytes()
                        3 -> addDummyPrefix = value.varint() != 0L
                        4 -> removeExtraWhitespace = value.varint() != 0L
                        5 -> escapeWhitespace = value.varint() != 0L
                    }
                }
            }
        }
        require(pieces.isNotEmpty()) { "Empty SentencePiece model" }
        var longest = 1
        var lowest = Float.MAX_VALUE
        var highest = -Float.MAX_VALUE
        pieces.forEachIndexed { id, piece ->
            when (piece.type) {
                NORMAL, USER_DEFINED -> {
                    ids[piece.text] = id
                    longest = maxOf(longest, piece.text.length)
                    if (piece.type == NORMAL) {
                        lowest = minOf(lowest, piece.score)
                        highest = maxOf(highest, piece.score)
                    }
                }
                BYTE -> BYTE_PIECE.matchEntire(piece.text)?.let { byteIds[it.groupValues[1].toInt(16)] = id }
            }
        }
        longestPiece = longest
        unknownScore = lowest - UNKNOWN_PENALTY
        userDefinedScore = highest
        unknownId = pieces.indexOfFirst { it.type == UNKNOWN }
        endId = pieces.indexOfFirst { it.text == "</s>" }
        require(unknownId >= 0 && endId >= 0) { "SentencePiece model has no unknown or end piece" }
        normalizer = if (charsMap.isEmpty()) null else CharsMap(charsMap)
    }

    fun encode(text: String): IntArray {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return IntArray(0)
        val length = normalized.length
        val score = FloatArray(length + 1)
        val start = IntArray(length + 1) { -1 }
        val id = IntArray(length + 1) { unknownId }
        var position = 0
        while (position < length) {
            val single = position + Character.charCount(normalized.codePointAt(position))
            var hasSingle = false
            var end = position + 1
            while (end <= length && end - position <= longestPiece) {
                val piece = ids[normalized.substring(position, end)]
                if (piece != null) {
                    val own = if (pieces[piece].type == USER_DEFINED) (end - position) * userDefinedScore - 0.1f else pieces[piece].score
                    val candidate = score[position] + own
                    if (start[end] < 0 || candidate > score[end]) {
                        score[end] = candidate; start[end] = position; id[end] = piece
                    }
                    if (end == single) hasSingle = true
                }
                end++
            }
            if (!hasSingle) {
                val candidate = score[position] + unknownScore
                if (start[single] < 0 || candidate > score[single]) {
                    score[single] = candidate; start[single] = position; id[single] = unknownId
                }
            }
            position = single
        }
        val spans = ArrayList<IntArray>()
        var end = length
        while (end > 0) { spans += intArrayOf(start[end], end, id[end]); end = start[end] }
        val output = ArrayList<Int>(spans.size)
        var previousUnknown = false
        for (span in spans.asReversed()) {
            if (span[2] != unknownId) { output += span[2]; previousUnknown = false; continue }
            if (byteFallback) {
                normalized.substring(span[0], span[1]).toByteArray(Charsets.UTF_8).forEach { byte ->
                    output += byteIds[byte.toInt() and 255].takeIf { it >= 0 } ?: unknownId
                }
            } else if (!previousUnknown) output += unknownId
            previousUnknown = true
        }
        return output.toIntArray()
    }

    fun decode(tokens: IntArray): String {
        val text = StringBuilder()
        val pending = ByteArrayOutputStream()
        fun flush() {
            if (pending.size() == 0) return
            text.append(String(pending.toByteArray(), Charsets.UTF_8))
            pending.reset()
        }
        for (token in tokens) {
            val piece = pieces[token]
            when (piece.type) {
                BYTE -> pending.write(BYTE_PIECE.matchEntire(piece.text)!!.groupValues[1].toInt(16))
                CONTROL -> Unit
                UNKNOWN -> flush()
                else -> { flush(); text.append(piece.text.replace(SPACE, ' ')) }
            }
        }
        flush()
        return text.toString().trim()
    }

    internal fun normalize(text: String): String {
        val input = text.toByteArray(Charsets.UTF_8)
        val output = ByteArrayOutputStream(input.size + 8)
        var position = 0
        var previousSpace = removeExtraWhitespace
        var started = false
        while (position < input.size) {
            val match = normalizer?.longestMatch(input, position)
            val consumed = match?.length ?: utf8Length(input, position)
            val source = match?.replacement ?: input
            var from = match?.start ?: position
            val to = match?.end ?: (position + consumed)
            position += consumed
            while (previousSpace && from < to && source[from] == BLANK) from++
            if (from < to) {
                if (!started) {
                    if (addDummyPrefix) if (escapeWhitespace) output.write(SPACE_BYTES) else output.write(BLANK.toInt())
                    started = true
                }
                for (index in from until to) {
                    if (escapeWhitespace && source[index] == BLANK) output.write(SPACE_BYTES) else output.write(source[index].toInt())
                }
                previousSpace = removeExtraWhitespace && source[to - 1] == BLANK
            }
        }
        val result = String(output.toByteArray(), Charsets.UTF_8)
        return if (removeExtraWhitespace) result.trimEnd(if (escapeWhitespace) SPACE else ' ') else result
    }

    private fun readPiece(message: ProtoReader): Piece {
        var text = ""
        var score = 0f
        var type = NORMAL
        message.forEach { field, value ->
            when (field) {
                1 -> text = String(value.bytes(), Charsets.UTF_8)
                2 -> score = value.float()
                3 -> type = value.varint().toInt()
            }
        }
        return Piece(text, score, type)
    }

    /** Compiled normalisation rules: a double-array trie of prefixes and a pool of replacements. */
    private class CharsMap(blob: ByteArray) {
        class Match(val length: Int, val replacement: ByteArray, val start: Int, val end: Int)

        private val units: IntArray
        private val pool: ByteArray

        init {
            val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
            val trieBytes = buffer.int
            require(trieBytes in 4..blob.size - 4 && trieBytes % 4 == 0) { "Damaged normalisation table" }
            units = IntArray(trieBytes / 4) { buffer.int }
            pool = blob.copyOfRange(4 + trieBytes, blob.size)
        }

        fun longestMatch(input: ByteArray, from: Int): Match? {
            var node = offset(units[0])
            var length = 0
            var value = -1
            var position = from
            while (position < input.size) {
                val key = input[position].toInt() and 255
                node = node xor key
                val unit = units.getOrElse(node) { return found(length, value) }
                if (unit and LABEL_MASK != key) break
                node = node xor offset(unit)
                position++
                if (unit ushr 8 and 1 == 1) {
                    length = position - from
                    value = units[node] and Int.MAX_VALUE
                }
            }
            return found(length, value)
        }

        private fun found(length: Int, value: Int): Match? {
            if (length == 0) return null
            var end = value
            while (end < pool.size && pool[end] != 0.toByte()) end++
            return Match(length, pool, value, end)
        }

        private fun offset(unit: Int) = (unit ushr 10) shl ((unit and (1 shl 9)) ushr 6)

        private companion object { const val LABEL_MASK = (1 shl 31) or 0xFF }
    }

    private companion object {
        const val UNIGRAM = 1L
        const val NORMAL = 1
        const val UNKNOWN = 2
        const val CONTROL = 3
        const val USER_DEFINED = 4
        const val BYTE = 6
        const val UNKNOWN_PENALTY = 10f
        const val SPACE = '\u2581'
        const val BLANK = ' '.code.toByte()
        val SPACE_BYTES = SPACE.toString().toByteArray(Charsets.UTF_8)
        val BYTE_PIECE = Regex("<0x([0-9A-Fa-f]{2})>")

        fun utf8Length(input: ByteArray, position: Int): Int {
            val lead = input[position].toInt() and 255
            val length = when { lead < 0x80 -> 1; lead < 0xE0 -> 2; lead < 0xF0 -> 3; else -> 4 }
            return minOf(length, input.size - position)
        }
    }
}

/** The few protobuf wire types that a SentencePiece model uses. */
private class ProtoReader(private val data: ByteArray, private var position: Int = 0, private val end: Int = data.size) {
    private var wire = 0

    fun forEach(visit: (field: Int, value: ProtoReader) -> Unit) {
        while (position < end) {
            val tag = readVarint()
            wire = (tag and 7).toInt()
            val before = position
            visit((tag ushr 3).toInt(), this)
            if (position == before) skip()
        }
    }

    fun varint(): Long { require(wire == 0); return readVarint() }

    fun float(): Float {
        require(wire == 5)
        return ByteBuffer.wrap(data, position, 4).order(ByteOrder.LITTLE_ENDIAN).float.also { position += 4 }
    }

    fun bytes(): ByteArray { val length = blockLength(); return data.copyOfRange(position, position + length).also { position += length } }

    fun message(): ProtoReader { val length = blockLength(); return ProtoReader(data, position, position + length).also { position += length } }

    private fun blockLength(): Int {
        require(wire == 2)
        val length = readVarint()
        require(length in 0..(end - position).toLong()) { "Damaged SentencePiece model" }
        return length.toInt()
    }

    private fun skip() {
        when (wire) {
            0 -> readVarint()
            1 -> position += 8
            2 -> { val length = blockLength(); position += length }
            5 -> position += 4
            else -> error("Damaged SentencePiece model")
        }
    }

    private fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            require(position < end && shift < 64) { "Damaged SentencePiece model" }
            val byte = data[position++].toInt()
            result = result or ((byte and 127).toLong() shl shift)
            if (byte and 128 == 0) return result
            shift += 7
        }
    }
}
