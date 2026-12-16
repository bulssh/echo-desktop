package dev.echodesktop.extensions.eapk

import dev.echodesktop.extensions.axml.AxmlFormatException
import dev.echodesktop.extensions.axml.AxmlParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Read-only view of an `.eapk` (an Android APK carrying an Echo extension).
 *
 * The archive is validated before anything is extracted: size limits, entry
 * count, and declared versus actual entry sizes (zip-bomb protection).
 */
class EapkFile private constructor(
    val file: File,
    val sha256: String,
    val manifest: ExtensionManifest,
    private val dexEntries: List<String>,
    private val resourceEntries: List<String>,
) {
    /** Reads each `classes*.dex` in Android load order. */
    fun readDexFiles(): List<ByteArray> = ZipFile(file).use { zip ->
        dexEntries.map { name -> zip.readLimited(zip.getEntry(name), MAX_DEX_BYTES) }
    }

    /** Java resources shipped at the APK root (read by extensions through the class loader). */
    fun forEachResource(action: (name: String, bytes: ByteArray) -> Unit) = ZipFile(file).use { zip ->
        resourceEntries.forEach { name -> action(name, zip.readLimited(zip.getEntry(name), MAX_RESOURCE_BYTES)) }
    }

    companion object {
        const val MAX_FILE_BYTES = 300L * 1024 * 1024
        const val MAX_DEX_BYTES = 64L * 1024 * 1024
        const val MAX_RESOURCE_BYTES = 16L * 1024 * 1024
        const val MAX_ENTRIES = 20_000
        private const val MAX_DEX_FILES = 32
        private val DEX_NAME = Regex("^classes(\\d*)\\.dex$")

        /** Opens and validates [file]. Throws [InvalidExtensionException] on any problem. */
        fun open(file: File): EapkFile {
            if (!file.isFile) throw InvalidExtensionException("file not found: ${file.name}")
            if (file.length() > MAX_FILE_BYTES) throw InvalidExtensionException("file is too large")
            try {
                val sha = sha256(file)
                ZipFile(file).use { zip ->
                    val entries = zip.entries().toList()
                    if (entries.size > MAX_ENTRIES) throw InvalidExtensionException("archive has too many entries")
                    val manifestEntry = zip.getEntry("AndroidManifest.xml")
                        ?: throw InvalidExtensionException("missing AndroidManifest.xml")
                    val manifestBytes = zip.readLimited(manifestEntry, AxmlParser.MAX_DOCUMENT_BYTES.toLong())
                    val manifest = ExtensionManifest.from(AxmlParser.parse(manifestBytes))

                    val dex = entries.map { it.name }.filter { DEX_NAME.matches(it) }
                        .sortedBy { DEX_NAME.find(it)!!.groupValues[1].toIntOrNull() ?: 1 }
                    if (dex.isEmpty()) throw InvalidExtensionException("archive contains no code (classes.dex)")
                    if (dex.size > MAX_DEX_FILES) throw InvalidExtensionException("too many dex files")

                    val resources = entries.filter { !it.isDirectory && isJavaResource(it.name) }.map { it.name }
                    return EapkFile(file, sha, manifest, dex, resources)
                }
            } catch (e: InvalidExtensionException) {
                throw e
            } catch (e: AxmlFormatException) {
                throw InvalidExtensionException("corrupted manifest: ${e.message}", e)
            } catch (e: ZipException) {
                throw InvalidExtensionException("not a valid archive: ${e.message}", e)
            } catch (e: IOException) {
                throw InvalidExtensionException("cannot read file: ${e.message}", e)
            }
        }

        /** Root entries that are plain Java resources (not Android-specific or signature files). */
        internal fun isJavaResource(name: String): Boolean {
            if (name.contains("..") || name.startsWith("/") || name.contains('\\')) return false
            if (DEX_NAME.matches(name)) return false
            // ServiceLoader registrations are needed (e.g. Ktor finds its HTTP engine this way).
            if (name.startsWith("META-INF/services/")) return name.length > "META-INF/services/".length && !name.endsWith("/")
            val excludedPrefixes = listOf("res/", "lib/", "assets/", "META-INF/", "kotlin/", "r/")
            if (excludedPrefixes.any { name.startsWith(it) }) return false
            return name != "AndroidManifest.xml" && name != "resources.arsc" && !name.endsWith(".class")
        }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun ZipFile.readLimited(entry: ZipEntry, limit: Long): ByteArray {
            if (entry.size > limit) throw InvalidExtensionException("entry ${entry.name} is too large")
            return getInputStream(entry).use { it.readAtMost(limit, entry.name) }
        }

        private fun InputStream.readAtMost(limit: Long, name: String): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw InvalidExtensionException("entry $name is too large once decompressed")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}
