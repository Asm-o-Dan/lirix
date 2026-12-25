package com.lirix.app.translations.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/** Products of int8 rows; the only hot loop of the engine, so a platform may supply a faster one. */
interface Int8Kernel {
    /** out[i * bRows + j] = dot(row i of [a], row j of [b]); both are row-major with [columns] columns, [b] starts at [bFrom]. */
    fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray)
}

object JvmInt8Kernel : Int8Kernel {
    override fun multiply(a: ByteArray, aRows: Int, b: ByteArray, bFrom: Int, bRows: Int, columns: Int, out: IntArray) {
        for (i in 0 until aRows) for (j in 0 until bRows) out[i * bRows + j] = dot(a, i * columns, b, bFrom + j * columns, columns)
    }

    private fun dot(a: ByteArray, aFrom: Int, b: ByteArray, bFrom: Int, length: Int): Int {
        var sum = 0
        for (k in 0 until length) sum += a[aFrom + k] * b[bFrom + k]
        return sum
    }
}

/**
 * A distilled translation model of Firefox Translations (Marian binary format, int8 weights):
 * transformer encoder, SSRU decoder, greedy search. Immutable after loading; [translate] may run on
 * several threads at once.
 */
class MarianStudentModel(file: ByteArray, private val kernel: Int8Kernel = JvmInt8Kernel) {
    /** Weights of `x · W` where they are in the file, one row per output: a copy would double the memory. */
    private class Matrix(val outputs: Int, val inputs: Int, val data: ByteArray, val from: Int, val scale: Float, val inputScale: Float)
    private class Affine(val weight: Matrix, val bias: FloatArray?)
    private class Norm(val scale: FloatArray, val bias: FloatArray)
    private class Attention(val query: Affine, val key: Affine, val value: Affine, val output: Affine, val norm: Norm)
    private class FeedForward(val first: Affine, val second: Affine, val norm: Norm)
    private class EncoderLayer(val attention: Attention, val feedForward: FeedForward)
    private class DecoderLayer(val gate: Affine, val state: Affine, val norm: Norm, val attention: Attention, val feedForward: FeedForward)

    private val width: Int
    private val heads: Int
    private val sourceEmbedding: Matrix
    private val targetEmbedding: Matrix
    private val outputBias: FloatArray
    private val encoder: List<EncoderLayer>
    private val decoder: List<DecoderLayer>

    val sourceVocabulary: Int get() = sourceEmbedding.outputs
    val targetVocabulary: Int get() = targetEmbedding.outputs

    init {
        val tensors = readTensors(file)
        val config = tensors["special:model.yml"]?.text() ?: error("Model has no configuration")
        fun option(name: String) = Regex("(?m)^$name: *(\\S+)").find(config)?.groupValues?.get(1) ?: error("Model has no $name")
        require(option("type") == "transformer" && option("transformer-decoder-autoreg") == "rnn" && option("dec-cell") == "ssru" &&
            option("transformer-postprocess") == "dan" && option("transformer-ffn-activation") == "relu") { "Unsupported model architecture" }
        width = option("dim-emb").toInt()
        heads = option("transformer-heads").toInt()
        require(width in 64..1024 && heads in 1..16 && width % heads == 0) { "Unsupported model size" }

        fun floats(name: String) = (tensors[name] ?: error("Model has no $name")).floats()
        fun matrix(name: String, embedding: Boolean = false): Matrix {
            val tensor = tensors[name] ?: error("Model has no $name")
            require(tensor.shape.size == 2) { "Unexpected shape of $name" }
            val (rows, columns) = tensor.shape
            val inputScale = tensors["${name}_QuantMultA"]?.scalar() ?: 0f
            return Matrix(if (embedding) rows else columns, if (embedding) columns else rows, file, tensor.int8(), tensor.quantisation(), inputScale)
        }
        fun affine(prefix: String, suffix: String) = Affine(matrix("${prefix}_W$suffix"), floats("${prefix}_b$suffix"))
        fun norm(prefix: String) = Norm(floats("${prefix}_ln_scale"), floats("${prefix}_ln_bias"))
        fun attention(prefix: String) = Attention(affine(prefix, "q"), affine(prefix, "k"), affine(prefix, "v"), affine(prefix, "o"), norm("${prefix}_Wo"))
        fun feedForward(prefix: String) = FeedForward(affine(prefix, "1"), affine(prefix, "2"), norm("${prefix}_ffn"))

        val shared = "Wemb" in tensors
        sourceEmbedding = matrix(if (shared) "Wemb" else "encoder_Wemb", embedding = true)
        targetEmbedding = if (shared) sourceEmbedding else matrix("decoder_Wemb", embedding = true)
        require(sourceEmbedding.inputs == width && targetEmbedding.inputs == width) { "Unexpected embedding size" }
        outputBias = floats("decoder_ff_logit_out_b")
        require(outputBias.size == targetEmbedding.outputs) { "Unexpected output size" }
        encoder = (1..option("enc-depth").toInt()).map { EncoderLayer(attention("encoder_l${it}_self"), feedForward("encoder_l${it}_ffn")) }
        decoder = (1..option("dec-depth").toInt()).map { layer ->
            val rnn = "decoder_l${layer}_rnn"
            DecoderLayer(affine(rnn, "f"), Affine(matrix("${rnn}_W"), null), norm("${rnn}_ffn"),
                attention("decoder_l${layer}_context"), feedForward("decoder_l${layer}_ffn"))
        }
    }

    /**
     * Target tokens without the end token, or null when the model did not finish within the length
     * limit (it repeats itself on some input): such a line has no trustworthy translation.
     */
    fun translate(source: IntArray, endOfSource: Int, endOfTarget: Int, checkpoint: () -> Unit = {}): IntArray? {
        require(source.isNotEmpty() && source.size < MAX_TOKENS && source.all { it in 0 until sourceVocabulary })
        val work = Workspace()
        val tokens = source + endOfSource
        val memory = encode(tokens, work, checkpoint)
        val keys = decoder.map { work.affine(it.attention.key, memory, tokens.size) }
        val values = decoder.map { work.affine(it.attention.value, memory, tokens.size) }
        val cells = decoder.map { FloatArray(width) }
        val output = ArrayList<Int>()
        val limit = tokens.size * 2 + 8
        var previous = -1
        for (step in 0 until limit) {
            checkpoint()
            var x = FloatArray(width)
            if (previous >= 0) embed(targetEmbedding, previous, x, 0)
            addPosition(x, 0, step)
            decoder.forEachIndexed { index, layer ->
                val gate = work.affine(layer.gate, x, 1)
                val state = work.affine(layer.state, x, 1)
                val cell = cells[index]
                for (k in 0 until width) {
                    val open = 1f / (1f + exp(-gate[k]))
                    cell[k] = open * cell[k] + (1f - open) * state[k]
                    x[k] += max(cell[k], 0f)
                }
                normalize(x, 1, layer.norm)
                x = attend(layer.attention, x, 1, keys[index], values[index], tokens.size, work)
                x = feedForward(layer.feedForward, x, 1, work)
            }
            val best = work.bestToken(targetEmbedding, outputBias, x)
            if (best == endOfTarget) return output.toIntArray()
            output += best
            previous = best
        }
        return null
    }

    private fun encode(tokens: IntArray, work: Workspace, checkpoint: () -> Unit): FloatArray {
        var x = FloatArray(tokens.size * width)
        tokens.forEachIndexed { row, token -> embed(sourceEmbedding, token, x, row); addPosition(x, row, row) }
        for (layer in encoder) {
            checkpoint()
            val keys = work.affine(layer.attention.key, x, tokens.size)
            val values = work.affine(layer.attention.value, x, tokens.size)
            x = attend(layer.attention, x, tokens.size, keys, values, tokens.size, work)
            x = feedForward(layer.feedForward, x, tokens.size, work)
        }
        return x
    }

    private fun embed(table: Matrix, token: Int, out: FloatArray, row: Int) {
        val factor = sqrt(width.toFloat()) / table.scale
        for (k in 0 until width) out[row * width + k] = table.data[table.from + token * width + k] * factor
    }

    private val timescales = FloatArray(width / 2) { exp(-ln(10_000.0) / (width / 2 - 1) * it).toFloat() }

    private fun addPosition(x: FloatArray, row: Int, position: Int) {
        val half = width / 2
        for (k in 0 until half) {
            val angle = (position.toDouble() * timescales[k]) % (2 * PI)
            x[row * width + k] += kotlin.math.sin(angle).toFloat()
            x[row * width + half + k] += kotlin.math.cos(angle).toFloat()
        }
    }

    private fun attend(layer: Attention, x: FloatArray, rows: Int, keys: FloatArray, values: FloatArray, length: Int, work: Workspace): FloatArray {
        val query = work.affine(layer.query, x, rows)
        val size = width / heads
        val scale = 1f / sqrt(size.toFloat())
        val mixed = FloatArray(rows * width)
        val weights = FloatArray(length)
        for (row in 0 until rows) for (head in 0 until heads) {
            val from = head * size
            var highest = -Float.MAX_VALUE
            for (item in 0 until length) {
                var sum = 0f
                for (k in from until from + size) sum += query[row * width + k] * keys[item * width + k]
                weights[item] = sum * scale
                highest = max(highest, weights[item])
            }
            var total = 0f
            for (item in 0 until length) { weights[item] = exp(weights[item] - highest); total += weights[item] }
            for (item in 0 until length) {
                val weight = weights[item] / total
                for (k in from until from + size) mixed[row * width + k] += weight * values[item * width + k]
            }
        }
        val out = work.affine(layer.output, mixed, rows)
        for (k in out.indices) out[k] += x[k]
        normalize(out, rows, layer.norm)
        return out
    }

    private fun feedForward(layer: FeedForward, x: FloatArray, rows: Int, work: Workspace): FloatArray {
        val hidden = work.affine(layer.first, x, rows)
        for (k in hidden.indices) if (hidden[k] < 0f) hidden[k] = 0f
        val out = work.affine(layer.second, hidden, rows)
        for (k in out.indices) out[k] += x[k]
        normalize(out, rows, layer.norm)
        return out
    }

    private fun normalize(x: FloatArray, rows: Int, norm: Norm) {
        for (row in 0 until rows) {
            val from = row * width
            var mean = 0f
            for (k in from until from + width) mean += x[k]
            mean /= width
            var variance = 0f
            for (k in from until from + width) { val d = x[k] - mean; variance += d * d }
            val factor = 1f / sqrt(variance / width + 1e-6f)
            for (k in 0 until width) x[from + k] = (x[from + k] - mean) * factor * norm.scale[k] + norm.bias[k]
        }
    }

    /** Buffers of one [translate] call. */
    private inner class Workspace {
        private var quantised = ByteArray(0)
        private var products = IntArray(0)

        fun affine(layer: Affine, x: FloatArray, rows: Int): FloatArray {
            val weight = layer.weight
            val scale = multiply(weight, x, rows)
            val out = FloatArray(rows * weight.outputs)
            val bias = layer.bias
            for (row in 0 until rows) for (k in 0 until weight.outputs) {
                val at = row * weight.outputs + k
                out[at] = products[at] * scale + (bias?.get(k) ?: 0f)
            }
            return out
        }

        fun bestToken(table: Matrix, bias: FloatArray, x: FloatArray): Int {
            val scale = multiply(table, x, 1)
            var best = 0
            var highest = -Float.MAX_VALUE
            for (token in 0 until table.outputs) {
                val score = products[token] * scale + bias[token]
                if (score > highest) { highest = score; best = token }
            }
            return best
        }

        /** Integer products go to [products]; returns the factor that turns them back into real numbers. */
        private fun multiply(weight: Matrix, x: FloatArray, rows: Int): Float {
            val cells = rows * weight.inputs
            if (quantised.size < cells) quantised = ByteArray(cells)
            if (products.size < rows * weight.outputs) products = IntArray(rows * weight.outputs)
            var inputScale = weight.inputScale
            if (inputScale <= 0f) {
                var highest = 1e-6f
                for (k in 0 until cells) highest = max(highest, kotlin.math.abs(x[k]))
                inputScale = 127f / highest
            }
            for (k in 0 until cells) {
                val value = x[k] * inputScale
                val rounded = if (value >= 0f) (value + 0.5f).toInt() else (value - 0.5f).toInt()
                quantised[k] = rounded.coerceIn(-127, 127).toByte()
            }
            kernel.multiply(quantised, rows, weight.data, weight.from, weight.outputs, weight.inputs, products)
            return 1f / (inputScale * weight.scale)
        }
    }

    private class Tensor(val type: Long, val shape: IntArray, private val file: ByteArray, private val from: Int, private val length: Int) {
        private val count = shape.fold(1) { total, size -> Math.multiplyExact(total, size) }
        private val buffer get() = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)

        fun text() = String(file, from, length, Charsets.UTF_8).trimEnd('\u0000')
        fun floats(): FloatArray {
            require(type == FLOAT && count.toLong() * 4 <= length) { "Unexpected tensor type" }
            val source = buffer
            return FloatArray(count) { source.getFloat(from + it * 4) }
        }
        /** Where the values start in the file. */
        fun int8(): Int {
            require(type == INT8 && count.toLong() + 4 <= length) { "Unexpected tensor type" }
            return from
        }
        /** The multiplier follows the values. */
        fun quantisation(): Float = buffer.getFloat(from + count).also { require(it.isFinite() && it > 0f) { "Damaged model" } }
        fun scalar(): Float = if (type == INT8) file[from] / quantisation() else buffer.getFloat(from)
    }

    private companion object {
        const val MAX_TOKENS = 512
        const val FLOAT = 0x0404L
        const val INT8 = 0x4101L

        fun readTensors(file: ByteArray): Map<String, Tensor> {
            val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
            require(file.size > 16 && buffer.long == 1L) { "Unknown model format" }
            val count = buffer.long
            require(count in 1..4_096) { "Damaged model" }
            val headers = Array(count.toInt()) { LongArray(4) { buffer.long } }
            fun size(value: Long): Int { require(value in 0..buffer.remaining().toLong()) { "Damaged model" }; return value.toInt() }
            val names = headers.map { header -> ByteArray(size(header[0])).also(buffer::get).let { String(it, Charsets.UTF_8).trimEnd('\u0000') } }
            val shapes = headers.map { header -> require(header[2] in 0..8) { "Damaged model" }; IntArray(header[2].toInt()) { buffer.int } }
            buffer.position(size(buffer.long) + buffer.position())
            return headers.indices.associate { index ->
                val length = size(headers[index][3])
                val tensor = Tensor(headers[index][1], shapes[index], file, buffer.position(), length)
                buffer.position(buffer.position() + length)
                names[index] to tensor
            }
        }
    }
}
