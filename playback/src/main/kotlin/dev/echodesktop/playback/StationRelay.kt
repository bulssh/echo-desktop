package dev.echodesktop.playback

import dev.echodesktop.core.playback.AdSign
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Sound of a station with its texts, one every [every] bytes. The players keep the title of these texts only: when one
 * announces an advert, its title is replaced by a mark that says so. Everything else goes through untouched.
 */
internal class StationRelay(source: InputStream, private val every: Int, /** Gets the sound without the texts. */ private val tap: LiveTap? = null) : FilterInputStream(source) {
    private var untilText = every
    private var text = ByteArray(0)
    private var given = 0
    private var lastBlock = ""
    private var lastMark: String? = null
    private var count = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (given == text.size && untilText == 0) {
            text = readText() ?: return -1
            given = 0
            untilText = every
        }
        if (given < text.size) {
            val n = minOf(len, text.size - given)
            text.copyInto(b, off, given, given + n)
            given += n
            return n
        }
        val n = super.read(b, off, minOf(len, untilText))
        if (n > 0) { untilText -= n; tap?.write(b, off, n) }
        return n
    }

    /** The next text with its length in front, as it is to be passed on; null at the end of the stream. */
    private fun readText(): ByteArray? {
        val size = super.read()
        if (size < 0) return null
        val bytes = ByteArray(size * UNIT)
        var filled = 0
        while (filled < bytes.size) {
            val n = super.read(bytes, filled, bytes.size - filled)
            if (n < 0) return null
            filled += n
        }
        val whole = byteArrayOf(size.toByte()) + bytes
        if (size == 0) return whole
        // The signs are in plain letters: any encoding will do to look for them.
        val block = String(bytes, Charsets.UTF_8).trimEnd('\u0000')
        // Some stations send the same text again and again.
        if (block != lastBlock) {
            lastBlock = block
            lastMark = AdSign.inBlock(block)?.let { AdSign.mark(it, ++count) }
        }
        val marked = "StreamTitle='${lastMark ?: return whole}';".toByteArray()
        val units = (marked.size + UNIT - 1) / UNIT
        return byteArrayOf(units.toByte()) + marked.copyOf(units * UNIT)
    }

    private companion object { const val UNIT = 16 }
}
