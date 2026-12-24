package dev.echodesktop.app

import ch.qos.logback.classic.AsyncAppender
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.filter.ThresholdFilter
import ch.qos.logback.classic.spi.Configurator
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.ConsoleAppender
import ch.qos.logback.core.OutputStreamAppender
import ch.qos.logback.core.rolling.FixedWindowRollingPolicy
import ch.qos.logback.core.rolling.RollingFileAppender
import ch.qos.logback.core.rolling.SizeBasedTriggeringPolicy
import ch.qos.logback.core.spi.ContextAwareBase
import ch.qos.logback.core.util.FileSize
import org.slf4j.Logger

/**
 * Logs go to %LOCALAPPDATA%\EchoDesktop\logs (path set by the application at startup):
 * - echo.log        INFO and above, kept small for a quick look (5 x 5 MB);
 * - echo-debug.log  everything from Echo at DEBUG (navigation, player, extension calls with
 *                   their duration, downloads), for troubleshooting (5 x 10 MB).
 *
 * Each line: local date and time with milliseconds and UTC offset, level, thread, session id, logger,
 * message. Secrets (authorization, cookies, tokens, passwords, signed URL parameters) are masked before
 * anything is written.
 *
 * Found by logback through META-INF/services. In code, not in a logback.xml: reading one loads the whole
 * XML library and takes 0.1 to 0.2 s at each start.
 */
class LogFiles : ContextAwareBase(), Configurator {
    override fun configure(context: LoggerContext): Configurator.ExecutionStatus {
        val folder = System.getProperty("echo.logDir") ?: (System.getProperty("java.io.tmpdir") + "/echo-desktop-logs")
        val pattern = pattern(System.getProperty("echo.session") ?: "-")
        val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
        root.level = Level.INFO
        root.addAppender(file(context, "FILE", "$folder/echo", "5MB", pattern).apply { addFilter(infoAndAbove()); start() })
        // Writing never blocks the interface; errors are never dropped.
        root.addAppender(AsyncAppender().apply {
            this.context = context
            name = "ASYNC_DEBUG"
            queueSize = 2048
            discardingThreshold = 0
            addAppender(file(context, "DEBUG_FILE", "$folder/echo-debug", "10MB", pattern).apply { start() })
            start()
        })
        root.addAppender(ConsoleAppender<ILoggingEvent>().apply {
            this.context = context
            name = "CONSOLE"
            addFilter(infoAndAbove())
            write("%d{HH:mm:ss.SSS} %-5level %logger{20} - %msg%n")
            start()
        })
        context.getLogger("dev.echodesktop").level = Level.DEBUG
        context.getLogger("EchoDesktop").level = Level.DEBUG
        context.getLogger("okhttp3").level = Level.WARN
        context.getLogger("org.jetbrains.skiko").level = Level.WARN
        return Configurator.ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY
    }

    /** `[path].log`, then `[path].1.log` to `[path].5.log` for the older ones. */
    private fun file(context: LoggerContext, name: String, path: String, size: String, pattern: String) =
        RollingFileAppender<ILoggingEvent>().apply {
            this.context = context
            this.name = name
            file = "$path.log"
            val appender = this
            rollingPolicy = FixedWindowRollingPolicy().apply {
                this.context = context
                setParent(appender)
                fileNamePattern = "$path.%i.log"
                minIndex = 1
                maxIndex = 5
                start()
            }
            triggeringPolicy = SizeBasedTriggeringPolicy<ILoggingEvent>().apply {
                this.context = context
                setMaxFileSize(FileSize.valueOf(size))
                start()
            }
            write(pattern)
        }

    private fun OutputStreamAppender<ILoggingEvent>.write(pattern: String) {
        val appender = this
        encoder = PatternLayoutEncoder().apply {
            context = appender.context
            setParent(appender)
            this.pattern = pattern
            start()
        }
    }

    private fun infoAndAbove() = ThresholdFilter().apply { setLevel("INFO"); start() }

    private companion object {
        const val MASK = """(?i)(authorization|cookie|token|password|secret|api[_-]?key)([=:]\s*)(?:(?:Bearer|Basic)\s+)?\S+"""
        const val MASK_URL = """(?i)([?&](?:sig|signature|token|key|auth|hmac|hdnea|policy|expires|access_token)[^=&\s]*=)[^&\s]+"""

        fun pattern(session: String): String {
            fun masked(text: String) = "%replace(%replace($text){'$MASK', '\$1\$2***'}){'$MASK_URL', '\$1***'}"
            return "%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %-5level [%thread] [$session] %logger{40} - ${masked("%msg")}%n${masked("%ex")}%nopex"
        }
    }
}
