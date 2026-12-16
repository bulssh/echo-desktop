package dev.echodesktop.extensions.loader

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.echodesktop.extensions.dex.DexConverter
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import org.slf4j.LoggerFactory
import java.io.File

/** Folders given to one extension. */
data class ExtensionFolders(
    /** Private data (`Application.getFilesDir()`). */
    val files: File,
    /** Private cache (`Application.getCacheDir()`). */
    val cache: File,
    /** Folder exposed as Android "external storage" (user-visible, e.g. downloads). */
    val externalStorage: File,
)

/** Turns a validated `.eapk` into a live [ExtensionClient]. */
class ExtensionInstantiator(
    /** Where converted jars are cached, keyed by archive SHA-256. */
    private val codeCacheDir: File,
    private val host: ClassLoader = ExtensionInstantiator::class.java.classLoader,
) {
    private val log = LoggerFactory.getLogger(ExtensionInstantiator::class.java)

    /** Returns the converted jar for [eapk], converting it only once per archive content. */
    fun convertedJar(eapk: EapkFile): File {
        val jar = File(codeCacheDir, "${eapk.manifest.id}-${eapk.sha256.take(16)}-v${dev.echodesktop.extensions.dex.DexConverter.VERSION}.jar")
        if (jar.isFile && jar.length() > 0) return jar
        val result = DexConverter.convert(eapk, jar)
        if (result.failedMethods.isNotEmpty()) {
            log.warn("Extension {}: {} untranslatable methods", eapk.manifest.id, result.failedMethods.size)
        }
        // Drop older conversions of the same extension.
        codeCacheDir.listFiles { f -> f.name.startsWith(eapk.manifest.id + "-") && f != jar }?.forEach { it.delete() }
        return jar
    }

    fun instantiate(eapk: EapkFile, folders: ExtensionFolders): Pair<ExtensionClient, ExtensionClassLoader> {
        val jar = convertedJar(eapk)
        val manifest = eapk.manifest
        val loader = ExtensionClassLoader(jar, host, "extension:${manifest.id}")
        try {
            loader.loadClass("android.app.ActivityThread")
                .getMethod(
                    "echoDesktopInit",
                    File::class.java, File::class.java, File::class.java, String::class.java,
                )
                .invoke(null, folders.files, folders.cache, folders.externalStorage, manifest.packageName ?: manifest.id)
            val clazz = loader.loadClass(manifest.className)
            if (!ExtensionClient::class.java.isAssignableFrom(clazz)) {
                throw InvalidExtensionException("${manifest.className} is not an Echo extension client")
            }
            val client = clazz.getDeclaredConstructor().newInstance() as ExtensionClient
            return client to loader
        } catch (e: InvalidExtensionException) {
            loader.close()
            throw e
        } catch (e: ReflectiveOperationException) {
            loader.close()
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
            throw InvalidExtensionException("cannot start extension ${manifest.id}: $cause", cause)
        } catch (e: LinkageError) {
            loader.close()
            val missing = e.message.orEmpty().replace('/', '.')
            if (e is NoClassDefFoundError && missing.startsWith("dev.brahmkshatriya.echo.common.")) {
                throw InvalidExtensionException(
                    "extension ${manifest.id} was built for another version of the Echo extension API " +
                        "(missing $missing); update the extension",
                    e,
                )
            }
            throw InvalidExtensionException("extension ${manifest.id} is incompatible: $e", e)
        }
    }
}
