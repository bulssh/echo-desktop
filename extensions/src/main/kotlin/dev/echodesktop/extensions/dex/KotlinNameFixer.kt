package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

/**
 * Some extensions reference Kotlin's mangled methods with `_` instead of `-`
 * (e.g. `kotlin.Result.constructor_impl` instead of `constructor-impl`): the name was changed
 * when the extension was built for Android. On the JVM those calls fail with NoSuchMethodError,
 * so references to `kotlin.*` methods ending in `_impl` are mapped back to the real name.
 */
object KotlinNameFixer {
    private const val SUFFIX = "_impl"

    private val remapper = object : Remapper(Opcodes.ASM9) {
        override fun mapMethodName(owner: String, name: String, descriptor: String): String =
            if (owner.startsWith("kotlin/") && name.endsWith(SUFFIX)) name.dropLast(SUFFIX.length) + "-impl" else name
    }

    /** The fixed class, or null when the class has no such reference. */
    fun fix(bytes: ByteArray): ByteArray? {
        if (!containsMarker(bytes)) return null
        val reader = ClassReader(bytes)
        val writer = ClassWriter(reader, 0)
        reader.accept(ClassRemapper(writer, remapper), 0)
        val out = writer.toByteArray()
        return if (out.contentEquals(bytes)) null else out
    }

    /** Fast pre-check on the constant pool text, to leave most classes untouched. */
    private fun containsMarker(bytes: ByteArray): Boolean {
        val marker = SUFFIX.toByteArray()
        outer@ for (i in 0..bytes.size - marker.size) {
            for (j in marker.indices) if (bytes[i + j] != marker[j]) continue@outer
            return true
        }
        return false
    }
}
