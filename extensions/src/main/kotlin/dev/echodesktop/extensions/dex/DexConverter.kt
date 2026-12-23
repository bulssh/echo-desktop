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
    const val VERSION = 11 // 11: Deezer's response left open at startup

    private fun rewriteNatives(root: java.nio.file.Path, constructors: TrivialConstructorFix) {
        val classes = Files.walk(root).use { paths -> paths.filter { it.toString().endsWith(".class") }.toList() }
        val jarInterfaces = HashMap<String, Boolean>()
        val instantiated = HashSet<String>()
        classes.forEach { path ->
            val bytes = Files.readAllBytes(path)
            runCatching { InterfaceCallFixer.isInterfaceClass(bytes) }.getOrNull()?.let {
                jarInterfaces[path.toString().removePrefix("/").removeSuffix(".class")] = it
            }
            runCatching { InstantiatedAbstractFixer.instantiated(bytes) }.getOrNull()?.let { instantiated += it }
            runCatching { constructors.recordCalls(bytes) }
        }
        val hostCache = HashMap<String, Boolean?>()
        val interfaceFixer = InterfaceCallFixer { owner ->
            jarInterfaces[owner] ?: hostCache.getOrPut(owner) { hostIsInterface(owner) }
        }
        classes.forEach { path ->
            var bytes = Files.readAllBytes(path)
            var dirty = false
            fun pass(what: String, step: (ByteArray) -> ByteArray?) {
                runCatching { step(bytes) }
                    .onFailure { log.warn("Cannot {} of {}: {}", what, path, it.toString()) }
                    .getOrNull()?.let { bytes = it; dirty = true }
            }
            pass("add removed constructors") { constructors.addMissingConstructors(it) }
            pass("fix Kotlin names") { KotlinNameFixer.fix(it) }
            pass("fix interface calls") { interfaceFixer.fix(it) }
            pass("fix abstract flag") { InstantiatedAbstractFixer.fix(it, instantiated) }
            pass("close unread responses") { UnclosedResponseFixer.fix(it) }
            pass("rewrite native methods") { NativeRewriter.rewrite(it) }
            if (dirty) Files.write(path, bytes)
        }
    }

    /** Interface status of a class provided by the application (Kotlin, kotlinx, JDK...). */
    private fun hostIsInterface(owner: String): Boolean? =
        (DexConverter::class.java.classLoader ?: ClassLoader.getSystemClassLoader())
            .getResourceAsStream("$owner.class")
            ?.use { runCatching { InterfaceCallFixer.isInterfaceClass(it.readBytes()) }.getOrNull() }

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
                val constructors = TrivialConstructorFix()
                eapk.readDexFiles().forEach { dex ->
                    Dex2jar.random = Random(0)
                    Dex2jar.from(constructors.reader(com.googlecode.d2j.reader.MultiDexFileReader.open(dex)))
                        .withExceptionHandler(handler)
                        .reUseReg(false)
                        .topoLogicalSort()
                        .skipDebug(false)
                        .optimizeSynchronized(true)
                        .computeFrames(true)
                        .doTranslate(root)
                }
                rewriteNatives(root, constructors)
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
