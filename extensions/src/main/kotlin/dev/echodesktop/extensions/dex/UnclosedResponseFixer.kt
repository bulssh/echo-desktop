package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode

/**
 * Deezer's `DeezerApi.getSid`, called at startup, reads a cookie in the headers of a response and
 * never closes it: the connection stays open until the garbage collector finds it (OkHttp then
 * warns that it "was leaked"). The response is closed as soon as its headers are read.
 *
 * Limited to the methods in [KNOWN]: elsewhere a response could still be used by the caller. A
 * version of the extension that closes or reads the body itself is left alone.
 */
object UnclosedResponseFixer {
    private const val RESPONSE = "okhttp3/Response"
    private const val HEADERS = "()Lokhttp3/Headers;"
    private val KNOWN = setOf("DeezerApi" to "getSid")

    /** The fixed class, or null when nothing had to change. */
    fun fix(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        val simpleName = reader.className.substringAfterLast('/')
        if (KNOWN.none { it.first == simpleName }) return null
        val node = ClassNode().also { reader.accept(it, 0) }
        val changed = node.methods.filter { (simpleName to it.name) in KNOWN }.count(::fix)
        return if (changed == 0) null else ClassWriter(reader, 0).also(node::accept).toByteArray()
    }

    private fun fix(method: MethodNode): Boolean {
        val calls = method.instructions.filterIsInstance<MethodInsnNode>()
        if (calls.any { it.usesBodyOrCloses() }) return false
        val reads = calls.filter { it.owner == RESPONSE && it.name == "headers" && it.desc == HEADERS }
        reads.forEach {
            method.instructions.set(
                it, MethodInsnNode(Opcodes.INVOKESTATIC, "dev/echodesktop/shim/HttpResponses", "headersOnly", "(L$RESPONSE;)Lokhttp3/Headers;", false),
            )
        }
        return reads.isNotEmpty()
    }

    private fun MethodInsnNode.usesBodyOrCloses() =
        name == "close" || owner == "kotlin/io/CloseableKt" || (owner == RESPONSE && name in setOf("body", "peekBody"))
}
