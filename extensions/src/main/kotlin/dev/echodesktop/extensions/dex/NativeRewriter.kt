package dev.echodesktop.extensions.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

/**
 * Makes extension code that depends on Android native libraries loadable on desktop:
 * `System.loadLibrary`/`System.load` become no-ops and `native` methods are given a body
 * that calls [dev.echodesktop.shim.NativeBridge]. Only classes whose code declares native
 * methods or loads libraries are changed.
 */
object NativeRewriter {
    private const val BRIDGE = "dev/echodesktop/shim/NativeBridge"

    /** Returns rewritten bytes, or null when the class does not need changes. */
    fun rewrite(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        if (!needsRewrite(reader)) return null
        val writer = ClassWriter(reader, ClassWriter.COMPUTE_MAXS)
        reader.accept(Visitor(writer), 0)
        return writer.toByteArray()
    }

    private fun needsRewrite(reader: ClassReader): Boolean {
        var found = false
        reader.accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor? {
                if (access and Opcodes.ACC_NATIVE != 0) found = true
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitMethodInsn(op: Int, owner: String, n: String, d: String, itf: Boolean) {
                        if (isLoad(op, owner, n, d)) found = true
                    }
                }
            }
        }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        return found
    }

    private fun isLoad(op: Int, owner: String, name: String, desc: String) =
        op == Opcodes.INVOKESTATIC && (owner == "java/lang/System" || owner == "java/lang/Runtime") &&
            (name == "loadLibrary" || name == "load") && desc == "(Ljava/lang/String;)V"

    private class Visitor(cv: ClassVisitor) : ClassVisitor(Opcodes.ASM9, cv) {
        private lateinit var owner: String

        override fun visit(version: Int, access: Int, name: String, sig: String?, superName: String?, interfaces: Array<out String>?) {
            owner = name
            super.visit(version, access, name, sig, superName, interfaces)
        }

        override fun visitMethod(access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor? {
            if (access and Opcodes.ACC_NATIVE != 0) {
                val mv = super.visitMethod(access and Opcodes.ACC_NATIVE.inv(), name, desc, sig, ex)
                generateBridgeBody(mv, access and Opcodes.ACC_STATIC != 0, name, desc)
                return null
            }
            val mv = super.visitMethod(access, name, desc, sig, ex) ?: return null
            return object : MethodVisitor(Opcodes.ASM9, mv) {
                override fun visitMethodInsn(op: Int, o: String, n: String, d: String, itf: Boolean) {
                    if (isLoad(op, o, n, d)) super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "loadLibrary", d, false)
                    else super.visitMethodInsn(op, o, n, d, itf)
                }
            }
        }

        private fun generateBridgeBody(mv: MethodVisitor, isStatic: Boolean, name: String, desc: String) {
            val args = Type.getArgumentTypes(desc)
            val ret = Type.getReturnType(desc)
            mv.visitCode()
            mv.visitLdcInsn(owner)
            mv.visitLdcInsn(name)
            mv.visitLdcInsn(desc)
            mv.visitLdcInsn(args.size)
            mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object")
            var local = if (isStatic) 0 else 1
            args.forEachIndexed { i, t ->
                mv.visitInsn(Opcodes.DUP)
                mv.visitLdcInsn(i)
                mv.visitVarInsn(t.getOpcode(Opcodes.ILOAD), local)
                box(mv, t)
                mv.visitInsn(Opcodes.AASTORE)
                local += t.size
            }
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "call",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;", false)
            unboxAndReturn(mv, ret)
            mv.visitMaxs(0, 0)
            mv.visitEnd()
        }

        private fun box(mv: MethodVisitor, t: Type) {
            val (cls, d) = when (t.sort) {
                Type.BOOLEAN -> "java/lang/Boolean" to "(Z)Ljava/lang/Boolean;"
                Type.CHAR -> "java/lang/Character" to "(C)Ljava/lang/Character;"
                Type.BYTE -> "java/lang/Byte" to "(B)Ljava/lang/Byte;"
                Type.SHORT -> "java/lang/Short" to "(S)Ljava/lang/Short;"
                Type.INT -> "java/lang/Integer" to "(I)Ljava/lang/Integer;"
                Type.LONG -> "java/lang/Long" to "(J)Ljava/lang/Long;"
                Type.FLOAT -> "java/lang/Float" to "(F)Ljava/lang/Float;"
                Type.DOUBLE -> "java/lang/Double" to "(D)Ljava/lang/Double;"
                else -> return
            }
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, cls, "valueOf", d, false)
        }

        private fun unboxAndReturn(mv: MethodVisitor, t: Type) {
            fun unbox(cls: String, method: String, d: String) {
                mv.visitTypeInsn(Opcodes.CHECKCAST, cls)
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, cls, method, d, false)
            }
            when (t.sort) {
                Type.VOID -> { mv.visitInsn(Opcodes.POP); mv.visitInsn(Opcodes.RETURN); return }
                Type.BOOLEAN -> unbox("java/lang/Boolean", "booleanValue", "()Z")
                Type.CHAR -> unbox("java/lang/Character", "charValue", "()C")
                Type.BYTE -> unbox("java/lang/Number", "byteValue", "()B")
                Type.SHORT -> unbox("java/lang/Number", "shortValue", "()S")
                Type.INT -> unbox("java/lang/Number", "intValue", "()I")
                Type.LONG -> unbox("java/lang/Number", "longValue", "()J")
                Type.FLOAT -> unbox("java/lang/Number", "floatValue", "()F")
                Type.DOUBLE -> unbox("java/lang/Number", "doubleValue", "()D")
                else -> mv.visitTypeInsn(Opcodes.CHECKCAST, t.internalName)
            }
            mv.visitInsn(t.getOpcode(Opcodes.IRETURN))
        }
    }
}
