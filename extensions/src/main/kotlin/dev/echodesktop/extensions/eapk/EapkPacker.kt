package dev.echodesktop.extensions.eapk

import dev.echodesktop.extensions.axml.AxmlWriter
import dev.echodesktop.extensions.axml.AxmlWriter.Companion.meta
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a desktop `.eapk` (binary `AndroidManifest.xml` + `classes.dex`) for an extension
 * developed in this repository. The archive is not a signed Android APK: it is meant for
 * Echo Desktop only, which reads the same manifest and code entries as Echo for Android.
 */
object EapkPacker {
    /** Manifest metadata keys, as written by the Echo extension template. */
    val REQUIRED = listOf("type", "class", "id", "name", "version", "author")

    fun pack(dex: File, output: File, metadata: Map<String, String>) {
        REQUIRED.forEach { require(!metadata[it].isNullOrBlank()) { "missing metadata '$it'" } }
        val type = metadata.getValue("type")
        val id = metadata.getValue("id")
        val entries = metadata.filterKeys { it != "type" }.map { (key, value) ->
            if (key == "version_code") meta(key, AxmlWriter.IntDec(value.toInt())) else meta(key, AxmlWriter.Str(value))
        }
        val manifest = AxmlWriter.Node(
            "manifest", listOf("package" to AxmlWriter.Str("dev.echodesktop.ext.$id")),
            listOf(
                AxmlWriter.Node("uses-feature", listOf("name" to AxmlWriter.Str(ExtensionManifest.FEATURE_PREFIX + type))),
                AxmlWriter.Node("application", listOf("label" to AxmlWriter.Str(metadata.getValue("name"))), entries),
            ),
        )
        output.parentFile?.mkdirs()
        ZipOutputStream(output.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml")); zip.write(AxmlWriter().write(manifest)); zip.closeEntry()
            zip.putNextEntry(ZipEntry("classes.dex")); dex.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
        }
        // Fails the build if the result is not readable by the application itself.
        EapkFile.open(output)
    }

    /** Usage: `EapkPacker <classes.dex> <output.eapk> key=value...` */
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 2) { "usage: EapkPacker <classes.dex> <output.eapk> key=value..." }
        val metadata = args.drop(2).associate { it.substringBefore('=') to it.substringAfter('=', "") }
        pack(File(args[0]), File(args[1]), metadata)
        println("Wrote ${args[1]}")
    }
}
