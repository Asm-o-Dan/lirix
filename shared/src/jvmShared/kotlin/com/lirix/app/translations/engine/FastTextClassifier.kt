package com.lirix.app.translations.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln

/**
 * Prediction with a compressed fastText classifier (`.ftz`, hierarchical softmax). Used with the
 * published language identification model `lid.176`; works offline and keeps no text.
 */
class FastTextClassifier(file: ByteArray) {
    data class Prediction(val label: String, val probability: Float)

    private class Node(var left: Int = -1, var right: Int = -1, var count: Long = Long.MAX_VALUE / 4)

    private val dimension: Int
    private val shortest: Int
    private val longest: Int
    private val buckets: Int
    private val words = HashMap<String, Int>()
    private val wordCount: Int
    private val labels = ArrayList<String>()
    private val pruned = HashMap<Int, Int>()
    private val input: QuantisedMatrix
    private val output: FloatArray
    private val tree: Array<Node>

    init {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        require(file.size > 64 && buffer.int == MAGIC && buffer.int == VERSION) { "Unknown classifier format" }
        dimension = buffer.int
        repeat(4) { buffer.int }
        require(buffer.int == 1) { "Word n-grams are not supported" }
        require(buffer.int == HIERARCHICAL_SOFTMAX) { "Unsupported classifier output" }
        buffer.int
        buckets = buffer.int
        shortest = buffer.int
        longest = buffer.int
        buffer.int
        buffer.double

        val entries = buffer.int
        wordCount = buffer.int
        val labelCount = buffer.int
        buffer.long
        val prunedCount = buffer.long
        require(dimension in 1..1_000 && entries == wordCount + labelCount && prunedCount in 0..5_000_000) { "Damaged classifier" }
        val counts = LongArray(labelCount)
        repeat(entries) { index ->
            val start = buffer.position()
            while (buffer.get() != 0.toByte()) Unit
            val text = String(file, start, buffer.position() - start - 1, Charsets.UTF_8)
            val count = buffer.long
            if (buffer.get() == 0.toByte()) words[text] = index
            else { counts[labels.size] = count; labels += text.removePrefix(LABEL) }
        }
        repeat(prunedCount.toInt()) { pruned[buffer.int] = buffer.int }
        require(labels.size == labelCount && buffer.get() == 1.toByte()) { "Only compressed classifiers are supported" }
        input = QuantisedMatrix(buffer)
        require(input.columns == dimension && buffer.get() == 0.toByte()) { "Unsupported classifier output" }
        require(buffer.long == labelCount.toLong() && buffer.long == dimension.toLong()) { "Damaged classifier" }
        output = FloatArray(labelCount * dimension) { buffer.float }
        tree = buildTree(counts)
    }

    /** Best labels first; empty when the text has nothing the model knows. */
    fun predict(text: String, limit: Int = 1): List<Prediction> {
        val features = features(text)
        if (features.isEmpty()) return emptyList()
        val hidden = FloatArray(dimension)
        features.forEach { input.addRow(it, hidden) }
        for (k in hidden.indices) hidden[k] /= features.size
        val scores = FloatArray(labels.size)
        fun visit(node: Int, score: Float) {
            if (node < labels.size) { scores[node] = score; return }
            var sum = 0f
            val row = (node - labels.size) * dimension
            for (k in 0 until dimension) sum += output[row + k] * hidden[k]
            val right = 1f / (1f + exp(-sum))
            visit(tree[node].left, score + ln(1f - right + 1e-5f))
            visit(tree[node].right, score + ln(right + 1e-5f))
        }
        visit(tree.lastIndex, 0f)
        return scores.indices.sortedByDescending { scores[it] }.take(limit).map { Prediction(labels[it], exp(scores[it]).coerceAtMost(1f)) }
    }

    private fun features(text: String): List<Int> {
        val found = ArrayList<Int>()
        for (word in text.split(SEPARATORS)) {
            if (word.isEmpty()) continue
            words[word]?.let { found += it }
            addSubwords("<$word>".toByteArray(Charsets.UTF_8), found)
        }
        if (found.isNotEmpty()) words[END]?.let { found += it }
        return found
    }

    private fun addSubwords(word: ByteArray, found: MutableList<Int>) {
        for (start in word.indices) {
            if (word[start].toInt() and 0xC0 == 0x80) continue
            var end = start
            var length = 1
            var hash = FNV_OFFSET
            while (end < word.size && length <= longest) {
                do { hash = (hash xor word[end].toInt()) * FNV_PRIME; end++ } while (end < word.size && word[end].toInt() and 0xC0 == 0x80)
                if (length >= shortest && !(length == 1 && (start == 0 || end == word.size))) {
                    val bucket = Integer.remainderUnsigned(hash, buckets)
                    pruned[bucket]?.let { found += wordCount + it }
                }
                length++
            }
        }
    }

    /** Huffman tree over label frequencies, exactly as the trainer builds it. */
    private fun buildTree(counts: LongArray): Array<Node> {
        val size = counts.size
        val nodes = Array(2 * size - 1) { Node() }
        for (index in 0 until size) nodes[index].count = counts[index]
        var leaf = size - 1
        var node = size
        for (index in size until 2 * size - 1) {
            val pair = IntArray(2) { if (leaf >= 0 && nodes[leaf].count < nodes[node].count) leaf-- else node++ }
            nodes[index].left = pair[0]
            nodes[index].right = pair[1]
            nodes[index].count = nodes[pair[0]].count + nodes[pair[1]].count
        }
        return nodes
    }

    private class QuantisedMatrix(buffer: ByteBuffer) {
        private val normalised = buffer.get() == 1.toByte()
        private val rows = buffer.long.toInt()
        val columns = buffer.long.toInt()
        private val codes = ByteArray(buffer.int).also(buffer::get)
        private val quantiser = Quantiser(buffer)
        private val normCodes = if (normalised) ByteArray(rows).also(buffer::get) else null
        private val normQuantiser = if (normalised) Quantiser(buffer) else null

        fun addRow(row: Int, out: FloatArray) {
            val norm = normCodes?.let { normQuantiser!!.centroids[it[row].toInt() and 255] } ?: 1f
            quantiser.add(codes, row, norm, out)
        }
    }

    private class Quantiser(buffer: ByteBuffer) {
        private val dimension = buffer.int
        private val parts = buffer.int
        private val partSize = buffer.int
        private val lastPartSize = buffer.int
        val centroids = FloatArray(dimension * CENTROIDS) { buffer.float }

        fun add(codes: ByteArray, row: Int, factor: Float, out: FloatArray) {
            for (part in 0 until parts) {
                val code = codes[row * parts + part].toInt() and 255
                val last = part == parts - 1
                val size = if (last) lastPartSize else partSize
                val from = part * CENTROIDS * partSize + code * size
                for (k in 0 until size) out[part * partSize + k] += factor * centroids[from + k]
            }
        }

        private companion object { const val CENTROIDS = 256 }
    }

    private companion object {
        const val MAGIC = 793_712_314
        const val VERSION = 12
        const val HIERARCHICAL_SOFTMAX = 1
        const val LABEL = "__label__"
        const val END = "</s>"
        const val FNV_OFFSET = -2_128_831_035
        const val FNV_PRIME = 16_777_619
        val SEPARATORS = Regex("[ \\n\\r\\t\\u000B\\f\\u0000]+")
    }
}
