package dev.echodesktop.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StartupArchiveTest {
    @TempDir lateinit var app: File
    private val original = listOf("[Application]", "app.classpath=\$APPDIR\\é.jar", "", "[JavaOptions]", "java-options=-XX:+UseG1GC", "java-options=-Decho.version=1", "java-options=--add-exports=a/b=ALL-UNNAMED")
    private val config get() = File(app, "Echo Desktop.cfg")
    private val archive get() = StartupArchive(app, "1", app)

    private fun reset() = config.writeText(original.joinToString("\r\n", postfix = "\r\n"), Charsets.ISO_8859_1)
    private fun lines() = config.readLines(Charsets.ISO_8859_1)

    @Test
    fun `the option is added once, and removed without touching the rest`() {
        reset()
        repeat(2) { archive.write(config, enable = true) }
        assertEquals(1, lines().count { it == StartupArchive.OPTION })
        assertEquals(StartupArchive.OPTION, lines()[lines().indexOf("[JavaOptions]") + 1])
        archive.write(config, enable = false)
        assertEquals(original, lines())
    }

    @Test
    fun `the archive is made with the options of the application`() {
        reset()
        archive.write(config, enable = true)
        val command = archive.command(File("java"), config, "a.jar;b.jar", File(app, "new"))
        assertTrue("-XX:+UseG1GC" in command)
        assertTrue("--add-exports=a/b=ALL-UNNAMED" in command)
        assertFalse(command.any { it.startsWith("-Decho") })
        assertEquals(1, command.count { it.startsWith("-XX:SharedArchiveFile") })
        assertEquals("a.jar;b.jar", command.last())
    }

    @Test
    fun `an archive refused by Java is given up, not made again at each launch`() {
        reset()
        archive.write(config, enable = true)
        File(app, "startup.classes").writeText("")
        File(app, "bin").mkdirs()
        File(app, "bin/java.exe").writeText("")
        File(app, "app.jsa").writeText("old")
        File(app, "startup.version").writeText("1")
        archive.prepare(accepted = true, classpath = "")
        assertTrue(StartupArchive.OPTION in lines())
        archive.prepare(accepted = false, classpath = "")
        assertEquals(original, lines())
    }
}
