package dev.echodesktop.extensions

import dev.echodesktop.extensions.axml.AxmlWriter
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Fixtures {
    val dex: ByteArray by lazy {
        val path = System.getProperty("fixture.dex") ?: error("fixture.dex system property not set")
        File(path).readBytes()
    }

    fun eapk(
        dir: File,
        id: String = "fixture",
        manifest: ByteArray = AxmlWriter().write(AxmlWriter.echoManifest(id = id)),
        dexBytes: ByteArray? = dex,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): File {
        val file = File(dir, "$id.eapk")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml")); zip.write(manifest); zip.closeEntry()
            if (dexBytes != null) { zip.putNextEntry(ZipEntry("classes.dex")); zip.write(dexBytes); zip.closeEntry() }
            extraEntries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
        return file
    }
}
