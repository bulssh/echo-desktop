package dev.echodesktop.extensions.axml

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes Android binary XML documents (the subset used by extension manifests). Used by tests and by [dev.echodesktop.extensions.eapk.EapkPacker]. */
class AxmlWriter(private val utf8: Boolean = true) {
    sealed interface Value
    data class Str(val value: String) : Value
    data class IntDec(val value: Int, val keepRaw: Boolean = false) : Value
    data class Bool(val value: Boolean) : Value

    data class Node(val name: String, val attrs: List<Pair<String, Value>>, val children: List<Node> = emptyList())

    private val strings = mutableListOf<String>()
    private fun idx(s: String): Int = strings.indexOf(s).takeIf { it >= 0 } ?: strings.size.also { strings += s }

    fun write(root: Node): ByteArray {
        val ns = "http://schemas.android.com/apk/res/android"
        val body = ByteArrayOutputStream()
        body.write(chunk(0x0100, 16, le(intArrayOf(1, -1, idx("android"), idx(ns)))))
        writeNode(root, ns, body)
        body.write(chunk(0x0103, 16, le(intArrayOf(1, -1, -1, idx(root.name)))))
        val pool = stringPool()
        val content = pool + body.toByteArray()
        return le16(0x0003) + le16(8) + le32(8 + content.size) + content
    }

    private fun writeNode(node: Node, ns: String, out: ByteArrayOutputStream) {
        val attrBytes = ByteArrayOutputStream()
        node.attrs.forEach { (name, value) ->
            val raw: Int
            val type: Int
            val data: Int
            when (value) {
                is Str -> { raw = idx(value.value); type = 0x03; data = idx(value.value) }
                is IntDec -> { raw = if (value.keepRaw) idx(value.value.toString()) else -1; type = 0x10; data = value.value }
                is Bool -> { raw = -1; type = 0x12; data = if (value.value) -1 else 0 }
            }
            attrBytes.write(le(intArrayOf(idx(ns), idx(name), raw)))
            attrBytes.write(le16(8) + byteArrayOf(0, type.toByte()) + le32(data))
        }
        val ext = le(intArrayOf(-1, idx(node.name))) + le16(20) + le16(20) + le16(node.attrs.size) +
            le16(0) + le16(0) + le16(0)
        out.write(chunk(0x0102, 16, le(intArrayOf(1, -1)) + ext + attrBytes.toByteArray()))
        node.children.forEach { child ->
            writeNode(child, ns, out)
            out.write(chunk(0x0103, 16, le(intArrayOf(1, -1, -1, idx(child.name)))))
        }
    }

    private fun stringPool(): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            val off = data.size()
            if (utf8) {
                val b = s.toByteArray(Charsets.UTF_8)
                data.write(len8(s.length)); data.write(len8(b.size)); data.write(b); data.write(0)
            } else {
                data.write(le16(s.length)); s.forEach { data.write(le16(it.code)) }; data.write(le16(0))
            }
            off
        }
        while (data.size() % 4 != 0) data.write(0)
        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val header = le(intArrayOf(strings.size, 0, if (utf8) 0x100 else 0, stringsStart, 0))
        val payload = header + le(offsets.toIntArray()) + data.toByteArray()
        return le16(0x0001) + le16(headerSize) + le32(8 + payload.size) + payload
    }

    private fun len8(n: Int): ByteArray = if (n < 0x80) byteArrayOf(n.toByte()) else byteArrayOf(((n shr 8) or 0x80).toByte(), n.toByte())
    private fun chunk(type: Int, header: Int, payload: ByteArray) = le16(type) + le16(header) + le32(8 + payload.size) + payload
    private fun le(values: IntArray): ByteArray =
        ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach { putInt(it) } }.array()
    private fun le16(v: Int) = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()
    private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    companion object {
        fun meta(name: String, value: Value) = Node("meta-data", listOf("name" to Str(name), "value" to value))

        /** A manifest equivalent to what Echo extension builds produce. */
        fun echoManifest(
            id: String = "fixture",
            className: String = "dev.echodesktop.fixture.FixtureExtension",
            type: String = "music",
            extra: List<Node> = emptyList(),
        ) = Node(
            "manifest", listOf("package" to Str("dev.echodesktop.fixture.$id")),
            listOf(
                Node("uses-feature", listOf("name" to Str("dev.brahmkshatriya.echo.$type"))),
                Node(
                    "application", listOf("label" to Str("Fixture")),
                    listOf(
                        meta("class", Str(className)),
                        meta("id", Str(id)),
                        meta("version", Str("1.0.0")),
                        meta("version_code", IntDec(7)),
                        meta("name", Str("Fixture $id")),
                        meta("description", Str("Test extension ✓ 日本語")),
                        meta("author", Str("Tests")),
                        meta("repo_url", Str("https://example.org/repo")),
                    ) + extra,
                ),
            ),
        )
    }
}
