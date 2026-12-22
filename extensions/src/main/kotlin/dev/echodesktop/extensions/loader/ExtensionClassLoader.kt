package dev.echodesktop.extensions.loader

import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLClassLoader
import java.util.Collections
import java.util.Enumeration

/**
 * Class loader for one converted extension.
 *
 * Delegation policy (in this order):
 * 1. JDK classes come from the platform loader.
 * 2. Desktop replacements for Android APIs ([SHIM_PREFIXES]) are defined *in this loader*
 *    from the host's bytes, so each extension gets private copies (own folders, own state)
 *    and its own bundled copies of those packages are ignored.
 * 3. The shared extension API ([API_PREFIXES]: Echo `common`, Kotlin, kotlinx, OkHttp, protobuf)
 *    comes from the host, so objects can be exchanged with the application. If the host does
 *    not have a class of such a package, the extension's own copy is used.
 * 4. Everything else comes from the extension jar only. Application classes are never visible.
 */
class ExtensionClassLoader(
    jar: File,
    private val host: ClassLoader,
    name: String,
) : URLClassLoader(name, arrayOf(jar.toURI().toURL()), getPlatformClassLoader()) {

    companion object {
        val API_PREFIXES = listOf(
            "dev.brahmkshatriya.echo.common.",
            "dev.echodesktop.shim.",
            "kotlin.",
            "kotlinx.coroutines.",
            "kotlinx.serialization.",
            "okhttp3.",
            "okio.",
            "com.google.protobuf.",
            // Part of Android, so extensions do not bundle it.
            "org.json.",
            "org.jetbrains.annotations.",
            "org.intellij.lang.annotations.",
        )
        val SHIM_PREFIXES = listOf("android.")

        init {
            registerAsParallelCapable()
        }
    }

    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
        val clazz = findLoadedClass(name) ?: when {
            SHIM_PREFIXES.any { name.startsWith(it) } -> defineShim(name)
            API_PREFIXES.any { name.startsWith(it) } ->
                runCatching { host.loadClass(name) }.getOrNull() ?: findClass(name)
            else -> runCatching { getPlatformClassLoader().loadClass(name) }.getOrNull() ?: findClass(name)
        }
        if (resolve) resolveClass(clazz)
        clazz
    }

    private fun defineShim(name: String): Class<*> {
        val resource = name.replace('.', '/') + ".class"
        val bytes = host.getResourceAsStream(resource)?.use { it.readBytes() }
            ?: throw ClassNotFoundException(
                "$name is an Android API that Echo Desktop does not provide",
            )
        return defineClass(name, bytes, 0, bytes.size)
    }

    override fun getResource(name: String): URL? =
        findResource(name) ?: if (isApiResource(name)) host.getResource(name) else getPlatformClassLoader().getResource(name)

    @Throws(IOException::class)
    override fun getResources(name: String): Enumeration<URL> {
        val own = findResources(name).toList()
        val shared = if (isApiResource(name)) host.getResources(name).toList() else emptyList()
        return Collections.enumeration(own + shared)
    }

    private fun isApiResource(name: String): Boolean {
        val dotted = name.replace('/', '.')
        return API_PREFIXES.any { dotted.startsWith(it) } || name.startsWith("META-INF/services/")
    }
}
