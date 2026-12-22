package dev.echodesktop.extensions.dex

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
import org.objectweb.asm.Type
import java.util.concurrent.ConcurrentHashMap

/**
 * R8 removes constructors that only call the parent one: `new Foo(x)` becomes `new-instance Foo`
 * followed by a call to the parent's `<init>(x)` (e.g. `Object.<init>()`), which Android accepts.
 * dex2jar turns that pair into `new Parent(x)`, so the extension gets a plain Object where it
 * expects a Comparator or a serializer ("Class java.lang.Object does not implement the requested
 * interface"), or an abstract parent cannot be created (InstantiationError).
 *
 * [reader] rewrites those calls to `Foo.<init>(x)` before the conversion and records them in
 * [constructors]; [addMissingConstructors] then gives Foo the constructor R8 removed, which calls
 * the parent's one.
 */
class TrivialConstructorFix {
    /** Removed constructors: class internal name -> (descriptor -> internal name of the parent called). */
    val constructors = ConcurrentHashMap<String, MutableMap<String, String>>()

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
                if (type != null && type != method.owner && !type.startsWith("[")) {
                    constructors.getOrPut(internal(type)) { ConcurrentHashMap() }[method.desc] = internal(method.owner)
                    return super.visitMethodStmt(op, args, Method(type, "<init>", method.parameterTypes, "V"))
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
    }

    /** Constructors called in the converted code: class internal name -> descriptors. */
    val called = ConcurrentHashMap<String, MutableSet<String>>()

    /**
     * Records the constructors [bytes] calls. A class created whose constructor does not exist
     * (removed by R8 and not seen by [reader]) then gets one that calls its superclass.
     */
    fun recordCalls(bytes: ByteArray) {
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                        if (opcode == Opcodes.INVOKESPECIAL && name == "<init>" && !owner.startsWith("[")) {
                            called.getOrPut(owner) { ConcurrentHashMap.newKeySet() } += descriptor
                        }
                    }
                }
            },
            ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
        )
    }

    /** Adds to [bytes] the constructors R8 removed from its class, or null when none is missing. */
    fun addMissingConstructors(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        val wanted = HashMap<String, String>()
        called[reader.className]?.forEach { wanted[it] = reader.superName ?: "java/lang/Object" }
        constructors[reader.className]?.let { wanted.putAll(it) }
        if (wanted.isEmpty()) return null
        if (reader.access and Opcodes.ACC_INTERFACE != 0) return null
        val existing = HashSet<String>()
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    if (name == "<init>" && descriptor != null) existing += descriptor
                    return null
                }
            },
            ClassReader.SKIP_CODE,
        )
        val missing = wanted.filterKeys { it !in existing }
        if (missing.isEmpty()) return null
        val writer = ClassWriter(reader, 0)
        reader.accept(writer, 0)
        missing.forEach { (descriptor, parent) ->
            val args = Type.getArgumentTypes(descriptor)
            val mv = writer.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_SYNTHETIC, "<init>", descriptor, null, null)
            mv.visitCode()
            mv.visitVarInsn(Opcodes.ALOAD, 0)
            var slot = 1
            args.forEach { t -> mv.visitVarInsn(t.getOpcode(Opcodes.ILOAD), slot); slot += t.size }
            // The parent may not be the direct superclass (R8 output): fine without the strict verifier.
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", descriptor, false)
            mv.visitInsn(Opcodes.RETURN)
            mv.visitMaxs(slot, slot)
            mv.visitEnd()
        }
        return writer.toByteArray()
    }

    private companion object {
        fun internal(descriptor: String) = descriptor.removePrefix("L").removeSuffix(";")
    }
}
