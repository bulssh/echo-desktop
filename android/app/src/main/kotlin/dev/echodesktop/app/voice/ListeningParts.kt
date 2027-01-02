package dev.echodesktop.app.voice

import dev.echodesktop.voice.Bzip2Input
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * What the phone needs to listen to songs: ONNX Runtime and the model that isolates the voice, taken from their authors
 * and checked, and the model that recognizes the sounds, which is in the application. All of it stays in [folder].
 */
internal class ListeningParts(private val folder: File, private val abis: List<String>) {
    /** A library inside of the archive of ONNX Runtime: only these bytes are asked for. */
    class Library(val abi: String, val from: Long, val packed: Long, val sha256: String)

    private val library = abis.firstNotNullOfOrNull { abi -> LIBRARIES.firstOrNull { it.abi == abi } }
    val libraryFile = File(folder, "libonnxruntime.so")
    private val voice = File(folder, "vocals.int8.onnx")
    private val sounds = File(folder, "sounds.int8.onnx")

    val isSupported: Boolean get() = library != null
    val isComplete: Boolean get() = libraryFile.isFile && voice.isFile && sounds.isFile

    /** Fetches what is missing. [onProgress] is between 0 and 1. */
    fun fetch(http: OkHttpClient, stopped: () -> Boolean, onProgress: (Float) -> Unit) {
        val library = library ?: throw IOException("No library for ${abis.joinToString()}")
        folder.mkdirs()
        var before = 0L
        val total = library.packed + VOICE_PACKED
        fun counted(input: InputStream) = object : FilterInputStream(input) {
            var count = 0L
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (stopped()) throw IOException("Stopped")
                return super.read(b, off, len).also { if (it > 0) { count += it; onProgress(((before + count).toFloat() / total).coerceAtMost(1f)) } }
            }
        }.buffered(BUFFER)
        if (!libraryFile.isFile) {
            val range = Request.Builder().url(ONNX_RUNTIME).header("Range", "bytes=${library.from}-${library.from + library.packed - 1}").build()
            http.newCall(range).execute().use { answer ->
                if (answer.code != 206) throw IOException("The library was refused: ${answer.code}")
                InflaterInputStream(counted(answer.body.byteStream()), Inflater(true)).use { keep(it, libraryFile, library.sha256) }
            }
        }
        before = library.packed
        if (!voice.isFile) http.newCall(Request.Builder().url(SPLEETER).build()).execute().use { answer ->
            if (!answer.isSuccessful) throw IOException("The model was refused: ${answer.code}")
            keep(tarEntry(Bzip2Input(counted(answer.body.byteStream())), "/${voice.name}"), voice, VOICE_SHA256)
        }
        if (!sounds.isFile) javaClass.getResourceAsStream("/voice/${sounds.name}")!!.use { keep(it, sounds, null) }
    }

    fun remove() { folder.deleteRecursively() }

    /** Nothing takes its final name before it is whole and the right one. */
    private fun keep(input: InputStream, target: File, sha256: String?) {
        val part = File(folder, "${target.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        part.outputStream().use { out ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                out.write(buffer, 0, n)
            }
        }
        val found = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha256 != null && found != sha256) { part.delete(); throw IOException("${target.name} is not the expected file") }
        // Android wants the code it loads not to be changeable.
        part.setReadOnly()
        if (!part.renameTo(target)) throw IOException("Cannot write ${target.name}")
    }

    internal companion object {
        const val ONNX_RUNTIME = "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.32.0/onnxruntime-android-1.32.0.aar"
        const val SPLEETER = "https://github.com/k2-fsa/sherpa-onnx/releases/download/source-separation-models/sherpa-onnx-spleeter-2stems-int8.tar.bz2"
        const val VOICE_SHA256 = "6e9721864c0c1a6d86eaae92de71637b2daeb3df769c9c536053b46be8dd10aa"

        /** The voice comes first in its archive: the rest is not downloaded. */
        private const val VOICE_PACKED = 24_500_000L
        private const val BUFFER = 64 * 1024
        private const val TAR_BLOCK = 512

        /** Places in version 1.32.0, the one of gradle/libs.versions.toml (ListeningPartsTest). */
        val LIBRARIES = listOf(
            Library("arm64-v8a", 367196, 13739663, "cdb41e8b7d0e3cb5e000c705e9904979c3b11de6e4614d2e4398e04ae8dcb1bb"),
            Library("armeabi-v7a", 14142879, 12461538, "082422326f55cf41b97818a319175489cff44aadbc745d629ad30098079c8b55"),
            Library("x86", 26636594, 16133006, "ace22f5a3294db59a74ef684444af208159dc154a3cb922c1ca8d25fb62709dd"),
            Library("x86_64", 42801596, 16496788, "d2f52d67e8c27c999d13ada4f2edd9b7d8aab5e8cf0afe59c825f01b990ea767"),
        )

        /** The file of a tar archive whose name ends with [name]. */
        fun tarEntry(input: InputStream, name: String): InputStream {
            val header = ByteArray(TAR_BLOCK)
            while (true) {
                input.readWhole(header)
                val path = String(header, 0, 100).substringBefore('\u0000')
                if (path.isEmpty()) throw IOException("$name is not in the archive")
                val size = String(header, 124, 12).trim { it == '\u0000' || it == ' ' }.ifEmpty { "0" }.toLong(8)
                if (path.endsWith(name)) return Limited(input, size)
                var left = (size + TAR_BLOCK - 1) / TAR_BLOCK
                while (left-- > 0) input.readWhole(header)
            }
        }

        private fun InputStream.readWhole(target: ByteArray) {
            var at = 0
            while (at < target.size) { val n = read(target, at, target.size - at); if (n < 0) throw IOException("The archive is cut short"); at += n }
        }
    }

    private class Limited(input: InputStream, private var left: Long) : FilterInputStream(input) {
        override fun read(): Int = if (left == 0L) -1 else super.read().also { left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            if (left == 0L) -1 else super.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it < 0) throw IOException("The archive is cut short") else left -= it }
    }
}
