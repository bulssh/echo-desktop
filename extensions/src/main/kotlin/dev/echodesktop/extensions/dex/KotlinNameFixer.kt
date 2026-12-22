package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import java.util.concurrent.ConcurrentHashMap

/**
 * Some extensions reference Kotlin's mangled methods with `_` instead of `-`
 * (e.g. `kotlin.Result.constructor_impl`, `kotlin.UByte.equals_impl0`): the names were changed
 * when the extension was built for Android. On the JVM those calls fail with NoSuchMethodError,
 * so a reference to a `kotlin.*` method that does not exist is mapped to the existing method whose
 * name only differs by `-` instead of `_` (looked up in the Kotlin library the application ships).
 */
object KotlinNameFixer {
    private val hostMethods = ConcurrentHashMap<String, Set<String>>()

    private fun methodsOf(owner: String): Set<String> = hostMethods.getOrPut(owner) {
        val loader = KotlinNameFixer::class.java.classLoader ?: ClassLoader.getSystemClassLoader()
        val bytes = loader.getResourceAsStream("$owner.class")?.use { it.readBytes() } ?: return@getOrPut emptySet()
        val names = HashSet<String>()
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    names += name
                    return null
                }
            },
            ClassReader.SKIP_CODE,
        )
        names
    }

    /** The real name of [name] in [owner], or null when it needs no change. */
    fun realName(owner: String, name: String): String? {
        if (!owner.startsWith("kotlin/") || '_' !in name) return null
        val methods = methodsOf(owner)
        if (methods.isEmpty() || name in methods) return null
        val all = name.replace('_', '-')
        if (all in methods) return all
        // Only some underscores may come from a '-' (e.g. "equals_impl0" -> "equals-impl0").
        name.indices.reversed().filter { name[it] == '_' }.forEach { i ->
            val candidate = name.substring(0, i) + "-" + name.substring(i + 1)
            if (candidate in methods) return candidate
        }
        return null
    }

    /** The fixed class, or null when the class has no such reference. */
    fun fix(bytes: ByteArray): ByteArray? {
        var changed = false
        val remapper = object : Remapper(Opcodes.ASM9) {
            override fun mapMethodName(owner: String, name: String, descriptor: String): String =
                realName(owner, name)?.also { changed = true } ?: name
        }
        val reader = ClassReader(bytes)
        val writer = ClassWriter(reader, 0)
        reader.accept(ClassRemapper(writer, remapper), 0)
        return if (changed) writer.toByteArray() else null
    }
}
