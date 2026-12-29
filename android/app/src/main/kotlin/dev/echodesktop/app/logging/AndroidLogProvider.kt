package dev.echodesktop.app.logging

import android.util.Log
import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Logger
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Sends the log of the application to the one of Android, and to a file that the user can share. */
class AndroidLogProvider : SLF4JServiceProvider {
    private val loggers = ConcurrentHashMap<String, Logger>()
    private val factory = ILoggerFactory { name -> loggers.getOrPut(name) { AndroidLogger(name) } }
    private val markers = BasicMarkerFactory()
    private val mdc = NOPMDCAdapter()

    override fun getLoggerFactory(): ILoggerFactory = factory
    override fun getMarkerFactory(): IMarkerFactory = markers
    override fun getMDCAdapter(): MDCAdapter = mdc
    override fun getRequestedApiVersion(): String = "2.0.99"
    override fun initialize() = Unit
}

private class AndroidLogger(name: String) : LegacyAbstractLogger() {
    private val own = name.startsWith("dev.echodesktop") || !name.contains('.')
    private val tag = "Echo/" + name.substringAfterLast('.')

    init { this.name = name }

    override fun isTraceEnabled() = false
    override fun isDebugEnabled() = own && LogFile.detailed
    override fun isInfoEnabled() = LogFile.detailed
    override fun isWarnEnabled() = true
    override fun isErrorEnabled() = true
    override fun getFullyQualifiedCallerName(): String? = null

    override fun handleNormalizedLoggingCall(level: Level, marker: Marker?, message: String?, arguments: Array<out Any?>?, throwable: Throwable?) {
        val text = MessageFormatter.basicArrayFormat(message, arguments).orEmpty()
        val priority = when (level) {
            Level.ERROR -> Log.ERROR
            Level.WARN -> Log.WARN
            Level.INFO -> Log.INFO
            else -> Log.DEBUG
        }
        val whole = if (throwable == null) text else "$text\n${Log.getStackTraceString(throwable)}"
        Log.println(priority, tag, whole)
        LogFile.write("${LogFile.now()} ${level.name.padEnd(5)} $tag: $whole\n")
    }
}

/** The last hundreds of kilobytes of the log, in two files. */
object LogFile {
    private const val MAX_BYTES = 512L * 1024
    private val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "log-file").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    @Volatile private var file: File? = null

    /** Each step is written in developer mode only; otherwise the log keeps the warnings and the errors. */
    @Volatile var detailed = false

    fun open(folder: File) {
        folder.mkdirs()
        file = File(folder, "echo.log")
    }

    fun now(): String = LocalDateTime.now().format(clock)

    fun write(line: String) {
        val target = file ?: return
        writer.execute {
            runCatching {
                if (target.length() > MAX_BYTES) target.renameTo(File(target.parentFile, "echo.previous.log"))
                target.appendText(line)
            }
        }
    }

    /** What was written, for a report. */
    fun files(): List<File> = file?.parentFile?.listFiles { f -> f.name.endsWith(".log") }?.sortedBy { it.lastModified() }.orEmpty()
}
