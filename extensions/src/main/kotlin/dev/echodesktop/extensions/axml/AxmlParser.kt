package dev.echodesktop.extensions.axml

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** An element of a decoded Android binary XML document. */
data class XmlElement(
    val name: String,
    val attributes: List<XmlAttribute>,
    val children: MutableList<XmlElement> = mutableListOf(),
) {
    /** Value of the attribute with this local name (namespace ignored), if present. */
    fun attr(localName: String): String? = attributes.firstOrNull { it.name == localName }?.value

    fun childrenNamed(name: String): List<XmlElement> = children.filter { it.name == name }
}

/** A decoded attribute; [value] is always rendered as a string. */
data class XmlAttribute(val namespace: String?, val name: String, val value: String?)

/** Thrown when a binary XML document is malformed or exceeds safety limits. */
class AxmlFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Minimal, defensive parser for the Android binary XML format (AXML) used by
 * `AndroidManifest.xml` inside APK files.
 *
 * Every offset and length read from the input is bounds-checked: malformed input
 * results in [AxmlFormatException], never in an unchecked exception or an
 * unbounded allocation.
 */
object AxmlParser {
    const val MAX_DOCUMENT_BYTES = 4 * 1024 * 1024
    private const val MAX_STRINGS = 200_000
    private const val MAX_DEPTH = 64
    private const val MAX_ELEMENTS = 100_000

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_START_NAMESPACE_TYPE = 0x0100
    private const val RES_XML_END_NAMESPACE_TYPE = 0x0101
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_CDATA_TYPE = 0x0104
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val UTF8_FLAG = 0x100
    private const val NO_INDEX = -1

    private const val TYPE_NULL = 0x00
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    fun parse(bytes: ByteArray): XmlElement = try {
        parseUnchecked(bytes)
    } catch (e: IndexOutOfBoundsException) {
        throw AxmlFormatException("truncated document: ${e.message}", e)
    }

    private fun parseUnchecked(bytes: ByteArray): XmlElement {
        if (bytes.size > MAX_DOCUMENT_BYTES) fail("document too large (${bytes.size} bytes)")
        if (bytes.size < 8) fail("document too small")
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val type = buf.u16(0)
        val headerSize = buf.u16(2)
        val total = buf.u32(4)
        if (type != RES_XML_TYPE) fail("not a binary XML document (type=0x${type.toString(16)})")
        if (headerSize < 8 || total > bytes.size.toLong() || total < headerSize) fail("invalid document header")

        var strings: List<String> = emptyList()
        val namespaces = HashMap<String, String>()
        val stack = ArrayDeque<XmlElement>()
        var root: XmlElement? = null
        var elements = 0
        var pos = headerSize
        val end = total.toInt()

        while (pos + 8 <= end) {
            val chunkType = buf.u16(pos)
            val chunkHeader = buf.u16(pos + 2)
            val chunkSize = buf.u32(pos + 4)
            if (chunkSize < 8 || chunkHeader < 8 || chunkHeader > chunkSize || pos + chunkSize > end) {
                fail("invalid chunk at offset $pos")
            }
            val size = chunkSize.toInt()
            when (chunkType) {
                RES_STRING_POOL_TYPE -> strings = readStringPool(buf, pos, size)
                RES_XML_RESOURCE_MAP_TYPE, RES_XML_CDATA_TYPE, RES_XML_END_NAMESPACE_TYPE -> Unit
                RES_XML_START_NAMESPACE_TYPE -> {
                    need(pos, 24, size)
                    val prefix = strings.getOrNull(buf.s32(pos + 16))
                    val uri = strings.getOrNull(buf.s32(pos + 20))
                    if (prefix != null && uri != null) namespaces[uri] = prefix
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    if (++elements > MAX_ELEMENTS) fail("too many elements")
                    if (stack.size >= MAX_DEPTH) fail("document nested too deeply")
                    val element = readElement(buf, pos, size, strings)
                    val parent = stack.lastOrNull()
                    if (parent == null) {
                        if (root != null) fail("multiple root elements")
                        root = element
                    } else {
                        parent.children.add(element)
                    }
                    stack.addLast(element)
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    if (stack.isEmpty()) fail("unbalanced end element")
                    stack.removeLast()
                }
                else -> Unit // Unknown chunks are skipped, as Android does.
            }
            pos += size
        }
        return root ?: fail("document has no root element")
    }

    private fun readElement(buf: ByteBuffer, pos: Int, size: Int, strings: List<String>): XmlElement {
        // Node header (16 bytes) + attrExt: ns, name, attrStart, attrSize, attrCount, id, class, style.
        need(pos, 36, size)
        val ext = pos + 16
        val name = strings.getOrNull(buf.s32(ext + 4)) ?: fail("element without a name")
        val attrStart = buf.u16(ext + 8)
        val attrSize = buf.u16(ext + 10)
        val attrCount = buf.u16(ext + 12)
        if (attrSize < 20) fail("invalid attribute size")
        val first = ext + attrStart
        need(pos, (first - pos) + attrCount.toLong() * attrSize, size)
        val attributes = (0 until attrCount).map { i ->
            val a = first + i * attrSize
            val ns = strings.getOrNull(buf.s32(a))
            val attrName = strings.getOrNull(buf.s32(a + 4)) ?: ""
            val raw = strings.getOrNull(buf.s32(a + 8))
            val dataType = buf.get(a + 15).toInt() and 0xFF
            val data = buf.s32(a + 16)
            XmlAttribute(ns, attrName, raw ?: typedValue(dataType, data, strings))
        }
        return XmlElement(name, attributes)
    }

    private fun typedValue(dataType: Int, data: Int, strings: List<String>): String? = when (dataType) {
        TYPE_NULL -> null
        TYPE_STRING -> strings.getOrNull(data)
        TYPE_INT_DEC -> data.toString()
        TYPE_INT_HEX -> "0x" + Integer.toHexString(data)
        TYPE_INT_BOOLEAN -> (data != 0).toString()
        TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
        TYPE_REFERENCE -> "@0x" + Integer.toHexString(data)
        else -> "#" + Integer.toHexString(data)
    }

    private fun readStringPool(buf: ByteBuffer, pos: Int, size: Int): List<String> {
        need(pos, 28, size)
        val count = buf.u32(pos + 8)
        val flags = buf.u32(pos + 16)
        val stringsStart = buf.u32(pos + 20)
        val headerSize = buf.u16(pos + 2)
        if (count > MAX_STRINGS) fail("string pool too large")
        need(pos, headerSize + count * 4, size)
        if (stringsStart > size) fail("invalid string pool data offset")
        val utf8 = (flags and UTF8_FLAG.toLong()) != 0L
        val dataStart = pos + stringsStart.toInt()
        val poolEnd = pos + size
        return (0 until count.toInt()).map { i ->
            val offset = buf.u32(pos + headerSize + i * 4)
            val at = dataStart.toLong() + offset
            if (at >= poolEnd) fail("string offset out of bounds")
            if (utf8) readUtf8(buf, at.toInt(), poolEnd) else readUtf16(buf, at.toInt(), poolEnd)
        }
    }

    private fun readUtf8(buf: ByteBuffer, start: Int, end: Int): String {
        var p = start
        fun len(): Int {
            if (p >= end) fail("truncated string")
            val first = buf.get(p++).toInt() and 0xFF
            if (first and 0x80 == 0) return first
            if (p >= end) fail("truncated string")
            val second = buf.get(p++).toInt() and 0xFF
            return ((first and 0x7F) shl 8) or second
        }
        len() // UTF-16 length, unused.
        val byteLen = len()
        if (p + byteLen > end) fail("string exceeds pool")
        // Read one by one: the bulk read at an offset only exists since Android 15.
        val bytes = ByteArray(byteLen) { i -> buf.get(p + i) }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun readUtf16(buf: ByteBuffer, start: Int, end: Int): String {
        var p = start
        if (p + 2 > end) fail("truncated string")
        var length = buf.u16(p)
        p += 2
        if (length and 0x8000 != 0) {
            if (p + 2 > end) fail("truncated string")
            length = ((length and 0x7FFF) shl 16) or buf.u16(p)
            p += 2
        }
        if (p.toLong() + length.toLong() * 2 > end) fail("string exceeds pool")
        val chars = CharArray(length) { i -> buf.getChar(p + i * 2) }
        return String(chars)
    }

    private fun need(pos: Int, required: Number, chunkSize: Int) {
        if (required.toLong() > chunkSize || required.toLong() < 0) fail("truncated chunk at offset $pos")
    }

    private fun ByteBuffer.u16(at: Int): Int = getShort(at).toInt() and 0xFFFF
    private fun ByteBuffer.u32(at: Int): Long = getInt(at).toLong() and 0xFFFFFFFFL
    private fun ByteBuffer.s32(at: Int): Int = getInt(at)

    private fun <T> List<T>.getOrNull(index: Int): T? =
        if (index == NO_INDEX || index < 0 || index >= size) null else this[index]

    private fun fail(message: String): Nothing = throw AxmlFormatException(message)
}
