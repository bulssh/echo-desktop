package dev.echodesktop.extensions.dex

import com.googlecode.d2j.Method
import com.googlecode.d2j.dex.BaseDexExceptionHandler
import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.node.DexMethodNode
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import org.objectweb.asm.MethodVisitor
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Random

/** Result of converting an extension's Dalvik bytecode to JVM bytecode. */
data class ConversionResult(val jar: File, val failedMethods: List<String>)

/**
 * Converts the `classes*.dex` of an [EapkFile] to a regular JVM `.jar` with dex2jar.
 *
 * Methods that cannot be translated are replaced by stubs that throw at runtime
 * (dex2jar's behaviour) and are reported in [ConversionResult.failedMethods] so
 * the user can be told the extension may be partially broken.
 */
object DexConverter {
    /** Bumped whenever the produced code changes, so cached jars are regenerated. */
    const val VERSION = 3 // 3: keeps META-INF/services, fixes kotlin *_impl names

    private fun rewriteNatives(root: java.nio.file.Path) {
        Files.walk(root).use { paths ->
            paths.filter { it.toString().endsWith(".class") }.toList().forEach { path ->
                val original = Files.readAllBytes(path)
                val fixed = runCatching { KotlinNameFixer.fix(original) }
                    .onFailure { log.warn("Cannot fix Kotlin names of {}: {}", path, it.toString()) }
                    .getOrNull()
                if (fixed != null) Files.write(path, fixed)
                val rewritten = runCatching { NativeRewriter.rewrite(fixed ?: original) }
                    .onFailure { log.warn("Cannot rewrite native methods of {}: {}", path, it.toString()) }
                    .getOrNull()
                if (rewritten != null) Files.write(path, rewritten)
            }
        }
    }

    private val log = LoggerFactory.getLogger(DexConverter::class.java)

    // Dex2jar keeps a global Random for deterministic output: conversions are serialized.
    private val lock = Any()

    fun convert(eapk: EapkFile, target: File): ConversionResult = synchronized(lock) {
        val failures = mutableListOf<String>()
        val handler = object : BaseDexExceptionHandler() {
            override fun handleFileException(e: Exception) {
                throw InvalidExtensionException("cannot read extension code: ${e.message}", e)
            }

            override fun handleMethodTranslateException(
                method: Method,
                methodNode: DexMethodNode,
                mv: MethodVisitor,
                e: Exception,
            ) {
                failures += "${method.owner}->${method.name}${method.desc}"
                log.warn("Could not translate {}.{}: {}", method.owner, method.name, e.toString())
                super.handleMethodTranslateException(method, methodNode, mv, e)
            }
        }

        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.delete()
        try {
            FileSystems.newFileSystem(tmp.toPath(), mapOf("create" to "true")).use { fs ->
                val root = fs.getPath("/")
                eapk.readDexFiles().forEach { dex ->
                    Dex2jar.random = Random(0)
                    Dex2jar.from(dex)
                        .withExceptionHandler(handler)
                        .reUseReg(false)
                        .topoLogicalSort()
                        .skipDebug(false)
                        .optimizeSynchronized(true)
                        .computeFrames(true)
                        .doTranslate(root)
                }
                rewriteNatives(root)
                eapk.forEachResource { name, bytes ->
                    val path = fs.getPath("/", name)
                    path.parent?.let { Files.createDirectories(it) }
                    if (!Files.exists(path)) Files.write(path, bytes)
                }
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: InvalidExtensionException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw InvalidExtensionException("cannot convert extension code: ${e.message}", e)
        }
        if (failures.isNotEmpty()) log.warn("{} method(s) of {} could not be translated", failures.size, eapk.manifest.id)
        ConversionResult(target, failures.toList())
    }
}
