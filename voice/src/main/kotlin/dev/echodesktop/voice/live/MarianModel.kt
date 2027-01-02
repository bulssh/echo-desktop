package dev.echodesktop.voice.live

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The numbers of a translation model of Firefox (Marian, 8 bits), as the graphs of tools/subtitles/translation_graph.py
 * want them. Those on 8 bits are kept turned in the file, and go from signed to unsigned: the processors without
 * the newest instructions then count right.
 */
internal class MarianModel(file: File) {
    class Numbers(val shape: LongArray, val bytes: ByteBuffer, val onBytes: Boolean)

    private class Entry(val kind: Long, val rows: Int, val columns: Int, val at: Int)

    private val data: ByteBuffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    private val entries = HashMap<String, Entry>()

    init {
        if (data.getLong() != 1L) throw IOException("Another kind of translation model")
        val count = data.getLong().toInt()
        if (count !in 1..MOST) throw IOException("Not a translation model")
        val heads = List(count) { LongArray(4) { data.getLong() } }
        val names = heads.map { head -> ByteArray(head[0].toInt()).also(data::get).decodeToString().trimEnd('\u0000') }
        val shapes = heads.map { head -> IntArray(head[2].toInt()) { data.getInt() } }
        var at = data.getLong().let { it.toInt() + data.position() }
        for (i in 0 until count) {
            entries[names[i]] = Entry(heads[i][1], shapes[i].getOrElse(shapes[i].size - 2) { 1 }, shapes[i].last(), at)
            at += heads[i][3].toInt()
        }
    }

    val width: Int get() = entry(WORDS).columns
    val words: Int get() = entry(WORDS).rows

    private fun entry(name: String) = entries[name] ?: throw IOException("$name is not in the model")

    /** What the graph calls [name]. */
    fun numbers(name: String): Numbers = when {
        name == "Words" -> bytes(entry(WORDS), turned = false)
        name == "WordsTurned" -> bytes(entry(WORDS), turned = true)
        name == "Words_scale" -> scale(entry(WORDS))
        name.endsWith("_scale") && name !in entries -> scale(entry(name.removeSuffix("_scale")))
        entry(name).kind == FLOATS -> entry(name).let { e ->
            val size = e.rows * e.columns * 4
            Numbers(longArrayOf(e.rows.toLong(), e.columns.toLong()), native(size).put(data.duplicate().position(e.at).limit(e.at + size) as ByteBuffer).flip() as ByteBuffer, false)
        }
        // Columns first in the file.
        else -> entry(name).let { e -> Numbers(longArrayOf(e.rows.toLong(), e.columns.toLong()), turn(e.at, e.columns, e.rows), true) }
    }

    private fun bytes(e: Entry, turned: Boolean) = if (turned) Numbers(longArrayOf(e.columns.toLong(), e.rows.toLong()), turn(e.at, e.rows, e.columns), true)
    else Numbers(longArrayOf(e.rows.toLong(), e.columns.toLong()), native(e.rows * e.columns).also { out -> for (i in 0 until e.rows * e.columns) out.put(i, (data.get(e.at + i) + 128).toByte()) }, true)

    private fun turn(at: Int, rows: Int, columns: Int): ByteBuffer {
        val out = native(rows * columns)
        for (r in 0 until rows) for (c in 0 until columns) out.put(c * rows + r, (data.get(at + r * columns + c) + 128).toByte())
        return out
    }

    /** What one step of the 8 bits is worth: kept upside down, after the numbers. */
    private fun scale(e: Entry) = Numbers(longArrayOf(), native(4).putFloat(0, 1 / data.getFloat(e.at + e.rows * e.columns)), false)

    private fun native(size: Int) = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())

    private companion object {
        const val WORDS = "Wemb"
        const val FLOATS = 0x404L
        const val MOST = 10_000
    }
}
