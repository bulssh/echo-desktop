package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * Some extensions (shrunk for Android) mark a class `abstract` although it has no abstract
 * method and is created with `new` elsewhere. The JVM then throws InstantiationError.
 * Such classes lose the `abstract` flag: with no abstract method this changes nothing else.
 */
object InstantiatedAbstractFixer {
    /** Internal names of the classes created with `new` in [bytes]. */
    fun instantiated(bytes: ByteArray): Set<String> {
        val out = HashSet<String>()
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitTypeInsn(opcode: Int, type: String) {
                        if (opcode == Opcodes.NEW) out += type
                    }
                }
            },
            ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
        )
        return out
    }

    /** The fixed class, or null when it does not need a change. */
    fun fix(bytes: ByteArray, instantiated: Set<String>): ByteArray? {
        val reader = ClassReader(bytes)
        val access = reader.access
        if (access and Opcodes.ACC_ABSTRACT == 0 || access and Opcodes.ACC_INTERFACE != 0) return null
        if (reader.className !in instantiated) return null
        var hasAbstractMethod = false
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    if (access and Opcodes.ACC_ABSTRACT != 0) hasAbstractMethod = true
                    return null
                }
            },
            ClassReader.SKIP_CODE,
        )
        if (hasAbstractMethod) return null
        val writer = ClassWriter(reader, 0)
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9, writer) {
                override fun visit(
                    version: Int,
                    access: Int,
                    name: String?,
                    signature: String?,
                    superName: String?,
                    interfaces: Array<out String>?,
                ) = super.visit(version, access and Opcodes.ACC_ABSTRACT.inv(), name, signature, superName, interfaces)

                override fun visitInnerClass(name: String?, outerName: String?, innerName: String?, access: Int) =
                    super.visitInnerClass(
                        name, outerName, innerName,
                        if (name == reader.className) access and Opcodes.ACC_ABSTRACT.inv() else access,
                    )
            },
            0,
        )
        return writer.toByteArray()
    }
}
