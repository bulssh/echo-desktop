package dev.echodesktop.extensions

import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Compatibility check against real third-party `.eapk` files.
 *
 * Runs only when `ECHO_REAL_EXTENSIONS_DIR` points to a folder of `.eapk` files
 * (downloaded by CI, never committed).
 */
class RealExtensionsCompatTest {
    @TempDir
    lateinit var dir: File

    @TestFactory
    fun `real extensions load on the JVM`(): List<DynamicTest> {
        val source = System.getenv("ECHO_REAL_EXTENSIONS_DIR")?.let(::File)
        assumeTrue(source != null && source.isDirectory, "ECHO_REAL_EXTENSIONS_DIR not set")
        val files = source!!.listFiles { f -> f.extension == "eapk" || f.extension == "apk" }.orEmpty().sortedBy { it.name }
        assumeTrue(files.isNotEmpty(), "no extension files found")
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                val eapk = EapkFile.open(file)
                val m = eapk.manifest
                println("${file.name}: id=${m.id} type=${m.type} class=${m.className} version=${m.version}")
                val folders = ExtensionFolders(File(dir, "${m.id}/files"), File(dir, "${m.id}/cache"), File(dir, "${m.id}/ext"))
                val (client, loader) = try {
                    ExtensionInstantiator(File(dir, "code")).instantiate(eapk, folders)
                } catch (e: Exception) {
                    println("  FAILED TO LOAD: " + generateSequence<Throwable>(e) { it.cause }.joinToString(" <- ") { it.toString() })
                    throw e
                }
                loader.use {
                    client.setSettings(dev.echodesktop.core.settings.KeyValueStore(File(dir, "${m.id}.json")))
                    val settings = runBlocking { withTimeout(30_000) { client.getSettingItems() } }
                    println("  ${settings.size} setting item(s); interfaces=" +
                        client.javaClass.allInterfaces().joinToString { it.simpleName })
                }
            }
        }
    }

    private fun Class<*>.allInterfaces(): Set<Class<*>> =
        (interfaces.flatMap { setOf(it) + it.allInterfaces() } + (superclass?.allInterfaces() ?: emptySet())).toSet()
}
