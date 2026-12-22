package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * dex2jar sometimes emits a plain `Methodref` for a call whose owner is an interface
 * (default or static interface methods, e.g. `HttpClientEngine.install`). The JVM rejects
 * such calls with `IncompatibleClassChangeError: ... must be InterfaceMethodref constant`.
 * This pass marks those calls as interface calls (and turns `invokevirtual` into
 * `invokeinterface`), which does not change the stack shape, so frames stay valid.
 *
 * @param isInterface tells whether an internal class name is an interface, null when unknown.
 */
class InterfaceCallFixer(private val isInterface: (String) -> Boolean?) {
    /** The fixed class, or null when nothing had to change. */
    fun fix(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        val writer = ClassWriter(reader, 0)
        var changed = false
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9, writer) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor {
                    val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                    return object : MethodVisitor(Opcodes.ASM9, mv) {
                        override fun visitMethodInsn(
                            opcode: Int,
                            owner: String,
                            name: String,
                            descriptor: String,
                            isItf: Boolean,
                        ) {
                            if (!isItf && !owner.startsWith("[") && isInterface(owner) == true) {
                                changed = true
                                val op = if (opcode == Opcodes.INVOKEVIRTUAL) Opcodes.INVOKEINTERFACE else opcode
                                super.visitMethodInsn(op, owner, name, descriptor, true)
                            } else {
                                super.visitMethodInsn(opcode, owner, name, descriptor, isItf)
                            }
                        }
                    }
                }
            },
            0,
        )
        return if (changed) writer.toByteArray() else null
    }

    companion object {
        /** Interface status of a class read from its bytes. */
        fun isInterfaceClass(bytes: ByteArray): Boolean =
            ClassReader(bytes).access and Opcodes.ACC_INTERFACE != 0
    }
}
