package dev.echodesktop.voice.live

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer

/** Cuts a text into the pieces that a translation model knows, and back (SentencePiece, unigram models). */
internal class SentencePieces(file: File) {
    private class Piece(val text: String, val score: Float, val kind: Int)

    private val pieces = read(file.readBytes())
    private val numbers = HashMap<String, Int>(pieces.size * 2).apply { pieces.forEachIndexed { i, p -> if (p.kind == NORMAL || p.kind == USER) put(p.text, i) } }
    private val longest = numbers.keys.maxOf { it.length }
    private val unknown = pieces.indexOfFirst { it.kind == UNKNOWN }
    private val unknownScore = pieces.filter { it.kind == NORMAL }.minOf { it.score } - 10

    val size: Int get() = pieces.size

    /** The most likely way to cut [text]. */
    fun encode(text: String): IntArray {
        val line = SPACE + Normalizer.normalize(text, Normalizer.Form.NFKC).replace(SPACES, " ").trim().replace(' ', SPACE)
        val best = FloatArray(line.length + 1) { Float.NEGATIVE_INFINITY }.also { it[0] = 0f }
        val from = IntArray(line.length + 1)
        val piece = IntArray(line.length + 1) { unknown }
        for (start in line.indices) {
            if (best[start] == Float.NEGATIVE_INFINITY) continue
            for (end in start + 1..minOf(line.length, start + longest)) {
                val number = numbers[line.substring(start, end)] ?: continue
                val score = best[start] + pieces[number].score
                if (score > best[end]) { best[end] = score; from[end] = start; piece[end] = number }
            }
            val next = start + Character.charCount(line.codePointAt(start))
            if (best[start] + unknownScore > best[next]) { best[next] = best[start] + unknownScore; from[next] = start; piece[next] = unknown }
        }
        val out = ArrayDeque<Int>()
        var at = line.length
        while (at > 0) {
            if (piece[at] != unknown || out.firstOrNull() != unknown) out.addFirst(piece[at])
            at = from[at]
        }
        return out.toIntArray()
    }

    fun decode(numbers: List<Int>): String = numbers.joinToString("") { pieces[it].run { if (kind == NORMAL || kind == USER) text else "" } }.replace(SPACE, ' ').trim()

    /** The pieces in the file, a protocol buffer: each is the field 1, with its text, its score and its kind. */
    private fun read(bytes: ByteArray): List<Piece> {
        val found = ArrayList<Piece>()
        fields(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)) { number, value ->
            if (number != 1 || value !is ByteBuffer) return@fields
            var text = ""
            var score = 0f
            var kind = NORMAL
            fields(value) { n, v -> when {
                n == 1 && v is ByteBuffer -> text = Charsets.UTF_8.decode(v).toString()
                n == 2 && v is Float -> score = v
                n == 3 && v is Long -> kind = v.toInt()
            } }
            found += Piece(text, score, kind)
        }
        return found
    }

    private fun fields(buffer: ByteBuffer, each: (Int, Any) -> Unit) {
        fun number(): Long {
            var all = 0L
            var shift = 0
            while (true) {
                val b = buffer.get().toLong()
                all = all or (b and 0x7f shl shift)
                if (b >= 0) return all
                shift += 7
            }
        }
        while (buffer.hasRemaining()) {
            val key = number().toInt()
            when (key and 7) {
                0 -> each(key shr 3, number())
                1 -> each(key shr 3, buffer.getLong())
                2 -> { val size = number().toInt(); each(key shr 3, buffer.slice().order(ByteOrder.LITTLE_ENDIAN).limit(size)); buffer.position(buffer.position() + size) }
                5 -> each(key shr 3, buffer.getFloat())
                else -> throw java.io.IOException("Not a list of pieces")
            }
        }
    }

    private companion object {
        const val NORMAL = 1
        const val UNKNOWN = 2
        const val USER = 4
        const val SPACE = '▁'
        val SPACES = Regex("\\s+")
    }
}
