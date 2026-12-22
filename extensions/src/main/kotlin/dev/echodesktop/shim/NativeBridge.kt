package dev.echodesktop.shim

import org.slf4j.LoggerFactory
import org.objectweb.asm.Type
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Target of the `native` methods of extension code that would load an Android native
 * library (the code is rewritten by [dev.echodesktop.extensions.dex.NativeRewriter]).
 * Known libraries (ffmpeg-kit) get a desktop implementation; anything else returns a
 * neutral value and is logged instead of crashing the extension.
 */
object NativeBridge {
    private val log = LoggerFactory.getLogger(NativeBridge::class.java)
    private val warned = ConcurrentHashMap.newKeySet<String>()

    /** Locates the ffmpeg executable; set by the application. */
    @Volatile var ffmpeg: () -> File? = { null }

    @JvmStatic
    fun loadLibrary(name: String) {
        log.debug("Ignored native library load: {}", name)
    }

    @JvmStatic
    fun call(owner: String, name: String, desc: String, args: Array<Any?>): Any? {
        val caller = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).callerClass
        if (owner.startsWith("com/arthenica/ffmpegkit/")) {
            FfmpegKitNatives.call(caller, owner.substringAfterLast('/'), name, args)?.let { return it.result }
        }
        if (warned.add("$owner.$name")) log.warn("Native method {}.{}{} is not available on desktop", owner, name, desc)
        return defaultValue(Type.getReturnType(desc))
    }

    fun defaultValue(type: Type): Any? = when (type.sort) {
        Type.BOOLEAN -> false
        Type.CHAR -> 0.toChar()
        Type.BYTE -> 0.toByte()
        Type.SHORT -> 0.toShort()
        Type.INT -> 0
        Type.LONG -> 0L
        Type.FLOAT -> 0f
        Type.DOUBLE -> 0.0
        else -> null
    }
}

/** Wraps a handled result (which may itself be null). */
class Handled(val result: Any?)
