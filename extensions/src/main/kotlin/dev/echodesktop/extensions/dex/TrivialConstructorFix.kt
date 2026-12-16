package dev.echodesktop.extensions.dex

import com.googlecode.d2j.DexLabel
import com.googlecode.d2j.Field
import com.googlecode.d2j.Method
import com.googlecode.d2j.reader.BaseDexFileReader
import com.googlecode.d2j.reader.Op
import com.googlecode.d2j.visitors.DexClassVisitor
import com.googlecode.d2j.visitors.DexCodeVisitor
import com.googlecode.d2j.visitors.DexFileVisitor
import com.googlecode.d2j.visitors.DexMethodVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.util.concurrent.ConcurrentHashMap

/**
 * R8 removes empty constructors: `new Foo()` becomes `new-instance Foo` followed by a call to
 * `Object.<init>()` on the new object, which Android accepts. dex2jar turns that pair into
 * `new Object()`, so the extension gets a plain Object where it expects a Comparator, a serializer...
 * (IncompatibleClassChangeError "Class java.lang.Object does not implement the requested interface").
 *
 * [reader] rewrites those calls to `Foo.<init>()` before the conversion and records Foo in [types];
 * [addMissingConstructors] then gives each recorded class the empty constructor R8 removed.
 */
class TrivialConstructorFix {
    /** Internal names of the classes whose empty constructor was removed. */
    val types: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun reader(delegate: BaseDexFileReader): BaseDexFileReader = object : BaseDexFileReader by delegate {
        override fun accept(dv: DexFileVisitor) = delegate.accept(wrap(dv))
        override fun accept(dv: DexFileVisitor, config: Int) = delegate.accept(wrap(dv), config)
        override fun accept(dv: DexFileVisitor, classIdx: Int, config: Int) = delegate.accept(wrap(dv), classIdx, config)
    }

    private fun wrap(file: DexFileVisitor) = object : DexFileVisitor(file) {
        override fun visit(access: Int, className: String?, superClass: String?, interfaceNames: Array<out String>?): DexClassVisitor? {
            val cv = super.visit(access, className, superClass, interfaceNames) ?: return null
            return object : DexClassVisitor(cv) {
                override fun visitMethod(accessFlags: Int, method: Method?): DexMethodVisitor? {
                    val mv = super.visitMethod(accessFlags, method) ?: return null
                    return object : DexMethodVisitor(mv) {
                        override fun visitCode(): DexCodeVisitor? = super.visitCode()?.let { CodeFix(it) }
                    }
                }
            }
        }
    }

    private inner class CodeFix(next: DexCodeVisitor) : DexCodeVisitor(next) {
        /** Registers holding a new, not yet initialised object, with its type. */
        private val pending = HashMap<Int, String>()

        override fun visitTypeStmt(op: Op, a: Int, b: Int, type: String) {
            if (op == Op.NEW_INSTANCE) pending[a] = type else pending.remove(a)
            super.visitTypeStmt(op, a, b, type)
        }

        override fun visitMethodStmt(op: Op, args: IntArray, method: Method) {
            val direct = op == Op.INVOKE_DIRECT || op == Op.INVOKE_DIRECT_RANGE
            if (direct && method.name == "<init>" && args.isNotEmpty()) {
                val type = pending.remove(args[0])
                if (type != null && type != OBJECT && method.owner == OBJECT && args.size == 1) {
                    types += type.removePrefix("L").removeSuffix(";")
                    return super.visitMethodStmt(op, args, Method(type, "<init>", arrayOf(), "V"))
                }
            }
            super.visitMethodStmt(op, args, method)
        }

        // Any other write to a register ends the tracking of the object it held.
        override fun visitStmt1R(op: Op, reg: Int) { pending.remove(reg); super.visitStmt1R(op, reg) }
        override fun visitStmt2R(op: Op, a: Int, b: Int) { pending.remove(a); super.visitStmt2R(op, a, b) }
        override fun visitStmt3R(op: Op, a: Int, b: Int, c: Int) { pending.remove(a); super.visitStmt3R(op, a, b, c) }
        override fun visitStmt2R1N(op: Op, a: Int, b: Int, n: Int) { pending.remove(a); super.visitStmt2R1N(op, a, b, n) }
        override fun visitConstStmt(op: Op, a: Int, value: Any?) { pending.remove(a); super.visitConstStmt(op, a, value) }
        override fun visitFieldStmt(op: Op, a: Int, b: Int, field: Field) { pending.remove(a); super.visitFieldStmt(op, a, b, field) }
        override fun visitLabel(label: DexLabel) { pending.clear(); super.visitLabel(label) }
    }

    /** Adds the empty constructor to [bytes] when its class is one of [types] and has none. */
    fun addMissingConstructors(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        if (reader.className !in types || reader.access and Opcodes.ACC_INTERFACE != 0) return null
        var hasEmpty = false
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    if (name == "<init>" && descriptor == "()V") hasEmpty = true
                    return null
                }
            },
            ClassReader.SKIP_CODE,
        )
        if (hasEmpty) return null
        val writer = ClassWriter(reader, 0)
        reader.accept(writer, 0)
        val mv = writer.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_SYNTHETIC, "<init>", "()V", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, reader.superName ?: "java/lang/Object", "<init>", "()V", false)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(1, 1)
        mv.visitEnd()
        return writer.toByteArray()
    }

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
    }
}
