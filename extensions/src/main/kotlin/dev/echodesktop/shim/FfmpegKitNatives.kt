package dev.echodesktop.shim

import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop implementation of ffmpeg-kit's JNI functions: commands run with the ffmpeg
 * executable (`ffmpeg.exe`) instead of the Android library. Output lines are forwarded
 * to ffmpeg-kit's `log` callback so sessions keep their logs.
 */
internal object FfmpegKitNatives {
    private val log = LoggerFactory.getLogger(FfmpegKitNatives::class.java)
    private val processes = ConcurrentHashMap<Long, Process>()
    @Volatile private var logLevel = 32

    fun call(caller: Class<*>, cls: String, name: String, args: Array<Any?>): Handled? = when (name) {
        "nativeFFmpegExecute" -> Handled(execute(caller, "ffmpeg", args[0] as Long, args[1] as Array<*>))
        "nativeFFprobeExecute" -> Handled(execute(caller, "ffprobe", args[0] as Long, args[1] as Array<*>))
        "nativeFFmpegCancel" -> { processes.remove(args[0] as Long)?.destroy(); Handled(null) }
        "getNativeLogLevel" -> Handled(logLevel)
        "setNativeLogLevel" -> { logLevel = args[0] as Int; Handled(null) }
        "getNativeFFmpegVersion", "getNativeVersion" -> Handled(version())
        "getNativeBuildDate" -> Handled("desktop")
        "getNativeAbi", "getNativeCpuAbi" -> Handled("x86_64")
        "isNativeLTSBuild" -> Handled(false)
        "getNativeBuildConf" -> Handled("")
        "messagesInTransmit" -> Handled(0)
        "registerNewNativeFFmpegPipe", "setNativeEnvironmentVariable" -> Handled(0)
        "enableNativeRedirection", "disableNativeRedirection", "ignoreNativeSignal" -> Handled(null)
        else -> null
    }

    private fun executable(tool: String): File? {
        val ffmpeg = NativeBridge.ffmpeg() ?: return null
        if (tool == "ffmpeg") return ffmpeg
        val name = if (ffmpeg.name.endsWith(".exe", true)) "$tool.exe" else tool
        return File(ffmpeg.parentFile, name).takeIf { it.isFile }
    }

    private fun execute(caller: Class<*>, tool: String, sessionId: Long, rawArgs: Array<*>): Int {
        val exe = executable(tool)
        if (exe == null) {
            emitLog(caller, sessionId, 16, "$tool was not found. Put $tool.exe next to Echo Desktop or in PATH.\n")
            return 1
        }
        val arguments = rawArgs.map { it.toString() }
        require(arguments.none { it.contains('\u0000') }) { "invalid argument" }
        val process = ProcessBuilder(listOf(exe.absolutePath, "-nostdin") .let { if (tool == "ffmpeg") it else listOf(exe.absolutePath) } + arguments)
            .redirectErrorStream(true)
            .start()
        processes[sessionId] = process
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line -> emitLog(caller, sessionId, 32, line + "\n") }
            }
            return process.waitFor()
        } finally {
            processes.remove(sessionId)
        }
    }

    private fun version(): String = runCatching {
        val exe = executable("ffmpeg") ?: return "unavailable"
        val p = ProcessBuilder(exe.absolutePath, "-version").redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readLine().orEmpty().removePrefix("ffmpeg version ").substringBefore(' ').also { p.destroy() }
    }.getOrDefault("unavailable")

    /** Calls `FFmpegKitConfig.log(long, int, byte[])` of the extension's own ffmpeg-kit copy. */
    private fun emitLog(caller: Class<*>, sessionId: Long, level: Int, text: String) {
        runCatching {
            val config = Class.forName("com.arthenica.ffmpegkit.FFmpegKitConfig", true, caller.classLoader)
            val m = config.getDeclaredMethod("log", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, ByteArray::class.java)
            m.isAccessible = true
            m.invoke(null, sessionId, level, text.toByteArray())
        }.onFailure { log.debug("ffmpeg-kit log callback unavailable: {}", it.toString()) }
    }
}
