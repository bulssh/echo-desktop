package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TrivialConstructorFixTest {
    private fun comparatorWithoutConstructor(): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "test/ByLength", null, "java/lang/Object", arrayOf("java/util/Comparator"))
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "compare", "(Ljava/lang/Object;Ljava/lang/Object;)I", null, null)
        mv.visitCode()
        mv.visitInsn(Opcodes.ICONST_0)
        mv.visitInsn(Opcodes.IRETURN)
        mv.visitMaxs(1, 3)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun `the removed empty constructor is added back and the class can be created`() {
        val fix = TrivialConstructorFix()
        fix.constructors["test/ByLength"] = mutableMapOf("()V" to "java/lang/Object")
        val fixed = assertNotNull(fix.addMissingConstructors(comparatorWithoutConstructor()))
        val cls = object : ClassLoader(javaClass.classLoader) {
            fun load() = defineClass("test.ByLength", fixed, 0, fixed.size)
        }.load()
        @Suppress("UNCHECKED_CAST")
        val comparator = cls.getDeclaredConstructor().newInstance() as Comparator<Any>
        listOf("bb", "a").sortedWith(comparator)
    }

    @Test
    fun `classes that were not rewritten are left alone`() {
        assertNull(TrivialConstructorFix().addMissingConstructors(comparatorWithoutConstructor()))
    }

    @Test
    fun `a constructor called by converted code but missing is added`() {
        val fix = TrivialConstructorFix()
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "test/Caller", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "make", "()Ljava/lang/Object;", null, null)
        mv.visitCode()
        mv.visitTypeInsn(Opcodes.NEW, "test/ByLength")
        mv.visitInsn(Opcodes.DUP)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "test/ByLength", "<init>", "()V", false)
        mv.visitInsn(Opcodes.ARETURN)
        mv.visitMaxs(2, 0)
        mv.visitEnd()
        cw.visitEnd()
        fix.recordCalls(cw.toByteArray())
        val fixed = assertNotNull(fix.addMissingConstructors(comparatorWithoutConstructor()))
        val cls = object : ClassLoader(javaClass.classLoader) {
            fun load() = defineClass("test.ByLength", fixed, 0, fixed.size)
        }.load()
        cls.getDeclaredConstructor().newInstance()
    }
}
