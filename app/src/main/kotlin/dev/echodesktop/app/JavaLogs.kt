package dev.echodesktop.app

import org.slf4j.LoggerFactory
import java.text.MessageFormat
import java.util.ResourceBundle

/**
 * Sends what Java itself logs (windows, fonts, network) to Echo's log files. Without it Java looks for
 * such a class in every jar, then sets up its own logging, while the creation of the window waits.
 */
open class JavaLogs : System.LoggerFinder() {
    override fun getLogger(name: String, module: Module): System.Logger = Log(name)

    private class Log(private val name: String) : System.Logger {
        private val target by lazy { LoggerFactory.getLogger(name) }

        override fun getName() = name

        /** Until Echo's logging is set up, asking it would make the window wait for it: only problems go through. */
        override fun isLoggable(level: System.Logger.Level): Boolean = when {
            level == System.Logger.Level.OFF -> false
            !ready -> level >= System.Logger.Level.WARNING
            else -> target.isEnabledForLevel(level.toSlf4j())
        }

        override fun log(level: System.Logger.Level, bundle: ResourceBundle?, message: String?, thrown: Throwable?) {
            if (isLoggable(level)) target.atLevel(level.toSlf4j()).setCause(thrown).log(translated(bundle, message))
        }

        override fun log(level: System.Logger.Level, bundle: ResourceBundle?, format: String?, vararg params: Any?) {
            if (!isLoggable(level)) return
            val text = translated(bundle, format)
            val filled = if (params.isEmpty() || text == null) text else runCatching { MessageFormat.format(text, *params) }.getOrDefault(text)
            target.atLevel(level.toSlf4j()).log(filled)
        }

        private fun translated(bundle: ResourceBundle?, message: String?) =
            if (bundle != null && message != null && bundle.containsKey(message)) bundle.getString(message) else message
    }

    companion object {
        /** Set once Echo's own logging works. */
        @Volatile var ready = false

        private fun System.Logger.Level.toSlf4j() = when (this) {
            System.Logger.Level.ALL, System.Logger.Level.TRACE -> org.slf4j.event.Level.TRACE
            System.Logger.Level.DEBUG -> org.slf4j.event.Level.DEBUG
            System.Logger.Level.INFO -> org.slf4j.event.Level.INFO
            System.Logger.Level.WARNING -> org.slf4j.event.Level.WARN
            System.Logger.Level.ERROR, System.Logger.Level.OFF -> org.slf4j.event.Level.ERROR
        }
    }
}

/** Never used: its name in META-INF/services ends Java's search there. */
class JavaLogsEnd : JavaLogs()
