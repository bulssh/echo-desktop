package dev.echodesktop.extensions.dex

import dev.echodesktop.shim.NativeBridge
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeRewriterTest {
    @TempDir lateinit var dir: File

    @AfterEach fun reset() { NativeBridge.ffmpeg = { null } }

    /** Defines the rewritten ffmpeg-kit double in an isolated loader, like an extension. */
    private fun loadRewritten(): Class<*> {
        val name = "com.arthenica.ffmpegkit.FFmpegKitConfig"
        val original = javaClass.classLoader.getResourceAsStream(name.replace('.', '/') + ".class")!!.readBytes()
        val bytes = NativeRewriter.rewrite(original)!!
        val loader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(n: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(n)) {
                if (n == name) findLoadedClass(n) ?: defineClass(n, bytes, 0, bytes.size) else super.loadClass(n, resolve)
            }
        }
        return loader.loadClass(name)
    }

    @Test
    fun `classes without natives are untouched`() {
        val bytes = javaClass.classLoader.getResourceAsStream("dev/echodesktop/extensions/dex/NativeRewriterTest.class")!!.readBytes()
        assertNull(NativeRewriter.rewrite(bytes))
    }

    @Test
    fun `native library loads become no-ops and unknown natives return defaults`() {
        val cls = loadRewritten()
        assertEquals(0.0, cls.getMethod("unknown").invoke(null))
        assertEquals("unavailable", cls.getMethod("version").invoke(null))
        // No ffmpeg: a clear message reaches the ffmpeg-kit log and the command fails.
        assertEquals(1, cls.getMethod("run", Array<String>::class.java).invoke(null, arrayOf("-version")))
        @Suppress("UNCHECKED_CAST")
        val logs = cls.getField("LOGS").get(null) as List<String>
        assertTrue(logs.single().contains("ffmpeg was not found"))
    }

    @Test
    fun `commands run with the ffmpeg executable`() {
        assumeTrue(!System.getProperty("os.name").startsWith("Windows"))
        val fake = File(dir, "ffmpeg").apply {
            writeText("#!/bin/sh\necho \"args: \$*\"\nexit 3\n")
            setExecutable(true)
        }
        NativeBridge.ffmpeg = { fake }
        val cls = loadRewritten()
        assertEquals(3, cls.getMethod("run", Array<String>::class.java).invoke(null, arrayOf("-i", "a b.mp3", "out.m4a")))
        @Suppress("UNCHECKED_CAST")
        val logs = cls.getField("LOGS").get(null) as List<String>
        assertEquals("args: -nostdin -i a b.mp3 out.m4a\n", logs.single())
    }
}
