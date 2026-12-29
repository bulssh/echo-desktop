package dev.echodesktop.extensions.loader

import android.annotation.SuppressLint
import android.os.Build
import dalvik.system.DexClassLoader
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

// The desktop converts the code of an extension for Java. Here Android runs it as it is.

/** Folders given to one extension: on Android it finds its own through the application. */
data class ExtensionFolders(val files: File, val cache: File, val externalStorage: File)

/** Classes of one extension. Those of the application come first, as in the original application. */
class ExtensionClassLoader(apk: File, libraries: File, host: ClassLoader, private val sharedPackages: List<String>) :
    DexClassLoader(apk.path, null, libraries.path, host), AutoCloseable {

    /** Extensions of one family exchange objects of these packages: the first one that loads a class loads it for all. */
    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (sharedPackages.none(name::startsWith)) return super.loadClass(name, resolve)
        return shared[name]?.get() ?: super.loadClass(name, resolve).also { shared[name] = WeakReference(it) }
    }

    /** Android lets the code go once nothing uses it any more. */
    override fun close() = Unit

    private companion object {
        val shared = ConcurrentHashMap<String, WeakReference<Class<*>>>()
    }
}

/** Turns a validated `.eapk` into a live [ExtensionClient]. */
class ExtensionInstantiator(private val codeDir: File, private val host: ClassLoader = ExtensionInstantiator::class.java.classLoader!!) {
    @Suppress("UNUSED_PARAMETER")
    fun instantiate(eapk: EapkFile, folders: ExtensionFolders): Pair<ExtensionClient, ExtensionClassLoader> {
        val manifest = eapk.manifest
        try {
            val loader = ExtensionClassLoader(code(eapk), libraries(eapk), host, manifest.preservedPackages)
            val type = loader.loadClass(manifest.className)
            if (!ExtensionClient::class.java.isAssignableFrom(type)) throw InvalidExtensionException("${manifest.className} is not an Echo extension client")
            return type.getDeclaredConstructor().newInstance() as ExtensionClient to loader
        } catch (e: InvalidExtensionException) {
            throw e
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw InvalidExtensionException("the extension failed to start: ${e.targetException}", e.targetException)
        } catch (e: ReflectiveOperationException) {
            throw InvalidExtensionException("cannot load the extension: ${e.message}", e)
        } catch (e: LinkageError) {
            throw InvalidExtensionException("the extension is not compatible: ${e.message}", e)
        }
    }

    /** A copy that nothing can write to any more: since Android 14, no other code is loaded. */
    @SuppressLint("SetWorldReadable")
    private fun code(eapk: EapkFile): File {
        val name = "${eapk.manifest.id}-${eapk.sha256.take(HASH)}"
        val copy = File(codeDir, "$name.apk")
        if (copy.isFile && copy.length() == eapk.file.length() && !copy.canWrite()) return copy
        codeDir.mkdirs()
        val partial = File(codeDir, "$name.tmp")
        partial.delete()
        eapk.file.copyTo(partial)
        check(partial.setReadOnly()) { "the code cannot be made read-only" }
        copy.delete()
        check(partial.renameTo(copy)) { "the code cannot be put in place" }
        // Older versions of this extension only: the identifier of another one may start with the same words.
        val older = Regex(Regex.escape(eapk.manifest.id) + "-[0-9a-f]{$HASH}(-lib)?\\..*|" + Regex.escape(eapk.manifest.id) + "-[0-9a-f]{$HASH}-lib")
        codeDir.listFiles { f -> older.matches(f.name) && !f.name.startsWith(name) }?.forEach { it.deleteRecursively() }
        return copy
    }

    /** Native libraries of the extension for the processor of this phone. */
    private fun libraries(eapk: EapkFile): File {
        val folder = File(codeDir, "${eapk.manifest.id}-${eapk.sha256.take(HASH)}-lib")
        if (folder.isDirectory) return folder
        val partial = File(folder.path + ".tmp").apply { deleteRecursively(); mkdirs() }
        ZipFile(eapk.file).use { zip ->
            val entries = zip.entries().toList()
            val abi = Build.SUPPORTED_ABIS.firstOrNull { abi -> entries.any { it.name.startsWith("lib/$abi/") } }
            entries.filter { abi != null && it.name.startsWith("lib/$abi/") && it.name.endsWith(".so") }.forEach { entry ->
                val target = File(partial, entry.name.substringAfterLast('/'))
                zip.getInputStream(entry).use { from -> target.outputStream().use { from.copyTo(it) } }
                target.setReadOnly()
            }
        }
        check(partial.renameTo(folder)) { "the libraries cannot be put in place" }
        return folder
    }

    private companion object {
        const val HASH = 16
    }
}
