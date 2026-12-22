package dev.echodesktop.telemetry

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.AppenderBase
import org.slf4j.LoggerFactory

/** Copies the application's log lines into the journal, tied to the session and the playback. */
internal class LogCapture(private val onLine: (Line) -> Unit) : AppenderBase<ILoggingEvent>() {
    class Line(val atMs: Long, val level: String, val logger: String, val thread: String, val message: String, val stack: String?, val severe: Boolean)

    override fun append(event: ILoggingEvent) {
        // The recorder's own lines would feed the recorder.
        if (event.loggerName.startsWith("dev.echodesktop.telemetry")) return
        onLine(
            Line(event.timeStamp, event.level.toString(), event.loggerName, event.threadName, event.formattedMessage.orEmpty(),
                event.throwableProxy?.let(ThrowableProxyUtil::asString), event.level.isGreaterOrEqual(Level.ERROR)),
        )
    }

    fun install() {
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as? Logger ?: return
        context = root.loggerContext
        name = "TELEMETRY"
        start()
        root.addAppender(this)
    }

    fun uninstall() {
        (LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as? Logger)?.detachAppender(this)
        stop()
    }
}
