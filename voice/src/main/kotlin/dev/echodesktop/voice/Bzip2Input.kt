package dev.echodesktop.voice

import java.io.IOException
import java.io.InputStream

/** Reads a bzip2 file, which neither Java nor Android has anything for. The sums inside are not checked: what is taken from it has its own. */
class Bzip2Input(private val input: InputStream) : InputStream() {
    private val blockSize: Int
    private var bitBuffer = 0
    private var bitCount = 0

    /** What is left to give of the block: each entry holds a byte, and above it the place of the next one. */
    private val table: IntArray
    private var place = 0
    private var left = 0
    private var over = false
    private var run = 0
    private var last = -1
    private var repeat = 0

    init {
        if (bits(16) != 0x425A || bits(8) != 'h'.code) throw IOException("Not a bzip2 file")
        blockSize = (bits(8) - '0'.code) * 100_000
        if (blockSize !in 100_000..900_000) throw IOException("Not a bzip2 file")
        table = IntArray(blockSize)
    }

    private fun bits(count: Int): Int {
        while (bitCount < count) {
            val byte = input.read()
            if (byte < 0) throw IOException("The file is cut short")
            bitBuffer = bitBuffer shl 8 or byte
            bitCount += 8
        }
        bitCount -= count
        return bitBuffer ushr bitCount and ((1 shl count) - 1)
    }

    override fun read(): Int {
        if (repeat > 0) { repeat--; return last }
        if (left == 0 && !nextBlock()) return -1
        val entry = table[place]
        place = entry ushr 8
        left--
        val byte = entry and 0xFF
        // After four equal bytes comes the number of those that follow.
        if (run == 4) {
            run = 0
            val kept = last
            repeat = byte
            return if (repeat > 0) { repeat--; kept } else { last = -1; read() }
        }
        if (byte == last) run++ else { run = 1; last = byte }
        return byte
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var count = 0
        while (count < length) {
            val byte = read()
            if (byte < 0) break
            target[offset + count++] = byte.toByte()
        }
        return if (count == 0) -1 else count
    }

    override fun close() = input.close()

    private fun nextBlock(): Boolean {
        if (over) return false
        val high = bits(24)
        val low = bits(24)
        if (high == 0x177245 && low == 0x385090) { over = true; return false }
        if (high != 0x314159 || low != 0x265359) throw IOException("The file is damaged")
        bits(16); bits(16)
        if (bits(1) != 0) throw IOException("Old kind of bzip2 file")
        val origin = bits(24)
        val symbols = symbols()
        val size = unpack(symbols)
        // Each byte is followed by the one that comes after it in the text.
        val starts = IntArray(256)
        for (i in 0 until size) starts[table[i] and 0xFF]++
        var sum = 0
        for (b in 0 until 256) { val n = starts[b]; starts[b] = sum; sum += n }
        for (i in 0 until size) { val to = starts[table[i] and 0xFF]++; table[to] = table[to] or (i shl 8) }
        if (origin >= size) throw IOException("The file is damaged")
        place = table[origin] ushr 8
        left = size
        run = 0
        last = -1
        return true
    }

    private fun symbols(): IntArray {
        val groups = bits(16)
        val used = ArrayList<Int>(256)
        for (i in 0 until 16) if (groups and (0x8000 ushr i) != 0) {
            val row = bits(16)
            for (j in 0 until 16) if (row and (0x8000 ushr j) != 0) used += i * 16 + j
        }
        return used.toIntArray()
    }

    /** Fills [table] with the bytes of the block and says how many there are. */
    private fun unpack(front: IntArray): Int {
        val alphabet = front.size + 2
        val tableCount = bits(3)
        val order = IntArray(tableCount) { it }
        val selectors = IntArray(bits(15)) {
            var j = 0
            while (bits(1) == 1) j++
            if (j >= tableCount) throw IOException("The file is damaged")
            val chosen = order[j]
            order.copyInto(order, 1, 0, j)
            order[0] = chosen
            chosen
        }
        val codes = Array(tableCount) {
            var length = bits(5)
            Codes(IntArray(alphabet) { while (bits(1) == 1) length += if (bits(1) == 0) 1 else -1; length })
        }
        var size = 0
        var zeros = 0
        var weight = 1
        var group = 0
        var inGroup = 0
        while (true) {
            if (inGroup == GROUP) { inGroup = 0; group++ }
            inGroup++
            val symbol = codes[selectors[group]].next()
            if (symbol <= 1) { zeros += weight shl symbol; weight = weight shl 1; continue }
            if (zeros > 0) {
                if (size + zeros > blockSize) throw IOException("The file is damaged")
                table.fill(front[0], size, size + zeros)
                size += zeros
                zeros = 0
                weight = 1
            }
            if (symbol == alphabet - 1) return size
            val at = symbol - 1
            val byte = front[at]
            front.copyInto(front, 1, 0, at)
            front[0] = byte
            if (size == blockSize) throw IOException("The file is damaged")
            table[size++] = byte
        }
    }

    /** One set of codes: the shorter a code, the more often its symbol comes. */
    private inner class Codes(lengths: IntArray) {
        private val limit = IntArray(LONGEST + 2) { -1 }
        private val base = IntArray(LONGEST + 2)
        private val sorted = lengths.indices.sortedBy { lengths[it] }.toIntArray()
        private val shortest = lengths.min()

        init {
            if (shortest < 1 || lengths.max() > LONGEST) throw IOException("The file is damaged")
            var code = 0
            var index = 0
            for (length in shortest..LONGEST) {
                val count = lengths.count { it == length }
                base[length] = index - code
                code += count
                index += count
                limit[length] = code - 1
                code = code shl 1
            }
        }

        fun next(): Int {
            var length = shortest
            var code = bits(length)
            while (code > limit[length]) {
                if (++length > LONGEST) throw IOException("The file is damaged")
                code = code shl 1 or bits(1)
            }
            return sorted[code + base[length]]
        }
    }

    private companion object {
        const val GROUP = 50
        const val LONGEST = 20
    }
}
