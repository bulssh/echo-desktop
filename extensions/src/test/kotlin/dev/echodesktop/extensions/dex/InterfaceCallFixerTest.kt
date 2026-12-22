package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InterfaceCallFixerTest {
    private fun caller(opcode: Int, owner: String): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Caller", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "run", "(Ljava/lang/Object;)V", null, null)
        mv.visitCode()
        if (opcode != Opcodes.INVOKESTATIC) mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(opcode, owner, "go", "()V", false)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun calls(bytes: ByteArray): List<Pair<Int, Boolean>> {
        val out = mutableListOf<Pair<Int, Boolean>>()
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(a: Int, n: String?, d: String?, s: String?, e: Array<out String>?) =
                    object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitMethodInsn(op: Int, o: String?, n: String?, d: String?, itf: Boolean) {
                            out += op to itf
                        }
                    }
            },
            0,
        )
        return out
    }

    @Test
    fun `virtual call on an interface becomes invokeinterface`() {
        val fixed = InterfaceCallFixer { it == "pkg/Engine" }.fix(caller(Opcodes.INVOKEVIRTUAL, "pkg/Engine"))!!
        assertEquals(listOf(Opcodes.INVOKEINTERFACE to true), calls(fixed))
    }

    @Test
    fun `static call on an interface gets the interface flag`() {
        val fixed = InterfaceCallFixer { it == "pkg/Engine" }.fix(caller(Opcodes.INVOKESTATIC, "pkg/Engine"))!!
        assertEquals(listOf(Opcodes.INVOKESTATIC to true), calls(fixed))
    }

    @Test
    fun `calls on classes or unknown owners are left alone`() {
        assertNull(InterfaceCallFixer { false }.fix(caller(Opcodes.INVOKEVIRTUAL, "pkg/Impl")))
        assertNull(InterfaceCallFixer { null }.fix(caller(Opcodes.INVOKEVIRTUAL, "pkg/Impl")))
    }

    @Test
    fun `interface status is read from class bytes`() {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT, "I", null, "java/lang/Object", null)
        cw.visitEnd()
        assertTrue(InterfaceCallFixer.isInterfaceClass(cw.toByteArray()))
    }
}
