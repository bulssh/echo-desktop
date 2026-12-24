package dev.echodesktop.app

import ch.qos.logback.classic.LoggerContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LogFilesTest {
    @TempDir(cleanup = CleanupMode.ON_SUCCESS) lateinit var folder: File
    private val before = System.getProperty("echo.logDir")

    @AfterEach
    fun restore() {
        if (before == null) System.clearProperty("echo.logDir") else System.setProperty("echo.logDir", before)
    }

    @Test
    fun `each file gets its levels, with secrets masked`() {
        System.setProperty("echo.logDir", folder.path)
        val context = LoggerContext().apply { mdcAdapter = ch.qos.logback.classic.util.LogbackMDCAdapter() }
        LogFiles().configure(context)
        val echo = context.getLogger("dev.echodesktop.Test")
        echo.debug("a detail")
        echo.info("password=abc next, Authorization: Bearer xyz, https://host/a?token_id=t1&x=2&sig=s1")
        echo.error("failed", IllegalStateException("cookie=c1"))
        context.getLogger("okhttp3.Call").info("not kept")
        context.getLogger("other").debug("not kept")
        context.stop() // Also writes what is still queued.

        val log = File(folder, "echo.log").readText()
        val debug = File(folder, "echo-debug.log").readText()
        assertFalse("a detail" in log)
        assertTrue("a detail" in debug)
        for (text in listOf(log, debug)) {
            assertTrue("password=*** next, Authorization: *** https://host/a?token_id=***&x=2&sig=***" in text, text)
            assertTrue("IllegalStateException: cookie=***" in text, text)
            assertFalse("not kept" in text)
        }
        assertTrue(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}(Z|[+-]\d\d:\d\d) INFO  \[.+] \[.+] dev\.echodesktop\.Test - password.*""").matches(log.lines().first()), log)
    }

    @Test
    fun `Java's own logs go to Echo's`() {
        val logger = System.getLogger("java.test")
        assertTrue(logger.isLoggable(System.Logger.Level.WARNING))
        JavaLogs.ready = true
        assertFalse(logger.isLoggable(System.Logger.Level.TRACE))
        assertEquals("JavaLogs", System.LoggerFinder.getLoggerFinder().javaClass.simpleName)
    }
}
