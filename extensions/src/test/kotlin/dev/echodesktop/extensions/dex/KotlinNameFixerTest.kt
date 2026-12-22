package dev.echodesktop.extensions.dex

import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KotlinNameFixerTest {
    private fun classCalling(owner: String, name: String): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "test/Caller", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "run", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, name, "(Ljava/lang/Object;)Ljava/lang/Object;", false)
        mv.visitInsn(Opcodes.ARETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun calledNames(bytes: ByteArray): List<String> {
        val names = mutableListOf<String>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(a: Int, n: String, d: String, s: String?, e: Array<out String>?) = object : MethodVisitor(Opcodes.ASM9) {
                override fun visitMethodInsn(op: Int, o: String, name: String, desc: String, itf: Boolean) { names += "$o.$name" }
            }
        }, 0)
        return names
    }

    @Test
    fun `kotlin impl names are restored and the class then runs on the JVM`() {
        val fixed = KotlinNameFixer.fix(classCalling("kotlin/Result", "constructor_impl"))!!
        assertEquals(listOf("kotlin/Result.constructor-impl"), calledNames(fixed))
        val cls = object : ClassLoader(javaClass.classLoader) {
            fun load() = defineClass("test.Caller", fixed, 0, fixed.size)
        }.load()
        assertEquals("x", cls.getMethod("run", Any::class.java).invoke(null, "x"))
    }

    @Test
    fun `names with a suffix after impl are restored`() {
        assertEquals("equals-impl0", KotlinNameFixer.realName("kotlin/UByte", "equals_impl0"))
        assertEquals("box-impl", KotlinNameFixer.realName("kotlin/UByte", "box_impl"))
        assertNull(KotlinNameFixer.realName("kotlin/UByte", "no_such_method"))
    }

    @Test
    fun `other classes are left alone`() {
        assertNull(KotlinNameFixer.fix(classCalling("com/example/Lib", "constructor_impl")))
        assertNull(KotlinNameFixer.fix(classCalling("kotlin/Result", "getOrNull")))
    }
}
