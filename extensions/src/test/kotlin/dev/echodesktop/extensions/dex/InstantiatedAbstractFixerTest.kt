package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstantiatedAbstractFixerTest {
    private fun abstractClass(name: String, withAbstractMethod: Boolean): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null)
        if (withAbstractMethod) {
            cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "x", "()V", null, null).visitEnd()
        }
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun creator(target: String): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Creator", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_STATIC, "make", "()V", null, null)
        mv.visitCode()
        mv.visitTypeInsn(Opcodes.NEW, target)
        mv.visitInsn(Opcodes.DUP)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, target, "<init>", "()V", false)
        mv.visitInsn(Opcodes.POP)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun `instantiated classes are found`() {
        assertEquals(setOf("pkg/Base"), InstantiatedAbstractFixer.instantiated(creator("pkg/Base")))
    }

    @Test
    fun `abstract flag is removed from an instantiated class without abstract method`() {
        val fixed = InstantiatedAbstractFixer.fix(abstractClass("pkg/Base", false), setOf("pkg/Base"))!!
        assertEquals(0, ClassReader(fixed).access and Opcodes.ACC_ABSTRACT)
    }

    @Test
    fun `really abstract or never instantiated classes are kept`() {
        assertNull(InstantiatedAbstractFixer.fix(abstractClass("pkg/Base", true), setOf("pkg/Base")))
        assertNull(InstantiatedAbstractFixer.fix(abstractClass("pkg/Base", false), emptySet()))
    }
}
