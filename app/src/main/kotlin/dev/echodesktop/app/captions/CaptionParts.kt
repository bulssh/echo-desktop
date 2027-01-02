package dev.echodesktop.app.captions

import dev.echodesktop.voice.Bzip2Input
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.DataInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** A language that Echo can write down when it is spoken, [size] being what has to be downloaded for it. */
enum class SpokenLanguage(val code: String, val size: Long, val countries: Set<String>, internal val sums: Map<String, String>) {
    French("fr", 57_220_361, setOf("FR", "BE", "CH", "LU", "MC", "CA", "SN", "CI", "ML", "CD", "CM", "MA", "TN", "DZ", "RE", "GP", "MQ", "HT"), sums(
        "e02facae1daf6f1f13da67ea3ace7c722516d0868d1768d78c0580bc22cc0c5b", "6aed547570e3ab5afc05429a017cedd3a056c16df3baa5703f02461cefa25bac",
        "a51eec759bcdcaae2614686fa2a8b57417b2d420dd55a5a5558b388d35a9b2b6", "fedfb9c844bfb2bf14171f8184863e3d617b815a8667bdd9fc9a3149fde73298",
    )),
    English("en", 57_267_600, setOf("GB", "US", "IE", "AU", "NZ", "CA", "ZA", "JM", "NG", "GH", "KE"), sums(
        "d4881c57449d581e0770fd53fa66c2fdc6cd167d92ece7c715e603defc96d9d4", "455ba38466fce8d5a57e7db68a323b684079ca4d9e1dd93a740d9b2429aae3b1",
        "d406f616736350e2a7df3e39398b78eb2fc1a2ca6973a19d3853fa3227e25b52", "396dbeb5f4858875690716084f54e90d339679d0ba3e6b5b584f3d7589254d2d",
    )),
    German("de", 57_565_698, setOf("DE", "AT", "CH", "LI"), sums(
        "6e83993d6967ec7a3498b055b7e85ace85b5d64d1b1e8773cb29a43a11f5edb5", "94a29592b403c53fa2231b478637da1ab4abcef7f5e46e432098416a4a3ed562",
        "28356bff070aea51ab1d725a3278e81d19f9300f860d3248a7014292264df15a", "86e8370994ff2c01149ba8c4f8709aa93cdc18914b27a717e291e96faf39a6eb",
    )),
    Spanish("es", 124_394_665, setOf("ES", "MX", "AR", "CO", "CL", "PE", "VE", "EC", "UY", "PY", "BO", "CR", "CU", "DO", "GT", "HN", "NI", "PA", "SV", "PR"), sums(
        "2d9f5ef87d1a5257f8a6687e21501c56f3aa2fcbfcfab9364dcc4ce4e06ae81b", "d4ce176b94b25f7acc88717bc3f704fcf5d6e131aaac2e0cabab3885541181ee",
        "dae35df88d676e320fcdb99217328e66dcf722bf11b0f2459e14ddb5b982ded5", "1be5e0a58e05d06d327df4c6b7b5e4f8aba01da6981eb016fcaceafc6a56680f",
    ));

    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } }
}

private fun sums(encoder: String, decoder: String, joiner: String, tokens: String) =
    mapOf("encoder.onnx" to encoder, "decoder.onnx" to decoder, "joiner.onnx" to joiner, "tokens.txt" to tokens)

/** A translation model of Firefox, from one language to another. */
class TranslationModel(val from: String, val to: String, val size: Long, internal val model: Pair<String, String>, internal val pieces: Pair<String, String>) {
    val name get() = "$from-$to"
}

/**
 * The models that write and translate what is said on the radio, taken from their authors the first time they are
 * needed, checked, and kept in [folder].
 */
class CaptionParts(private val folder: File, private val http: OkHttpClient) {
    /** What is needed to go from a language to another: nothing for the same one, through English when there is no other way. Null when it cannot be done. */
    fun translations(from: String, to: String): List<TranslationModel>? = when {
        from == to -> emptyList()
        else -> model(from, to)?.let(::listOf) ?: listOf(model(from, PIVOT) ?: return null, model(PIVOT, to) ?: return null)
    }

    /** The languages that something can be translated to. */
    val targets: List<String> get() = (MODELS.map { it.to }).distinct()

    fun speech(language: SpokenLanguage) = File(folder, "speech-${language.code}")
    fun translation(model: TranslationModel) = File(folder, "translation-${model.name}")

    fun missing(language: SpokenLanguage, translations: List<TranslationModel>): Long =
        (if (speech(language).isDirectory) 0 else language.size) + translations.filterNot { translation(it).isDirectory }.sumOf { it.size }

    /** Room that everything takes on the disk. */
    fun keptBytes(): Long = folder.walk().filter { it.isFile }.sumOf { it.length() }

    /** A language in use keeps its files: Windows refuses to move them, and half a language would be worse than all of it. */
    fun remove() {
        folder.listFiles().orEmpty().forEach { kept ->
            val away = File(folder, "${kept.name.removeSuffix(PART)}$PART")
            if (kept == away || kept.renameTo(away)) away.deleteRecursively()
        }
    }

    /** Blocks until everything is there. [onProgress] is between 0 and 1; [stopped] gives up. */
    fun fetch(language: SpokenLanguage, translations: List<TranslationModel>, stopped: () -> Boolean, onProgress: (Float) -> Unit) {
        val total = missing(language, translations).coerceAtLeast(1)
        var done = 0L
        fun InputStream.counted() = object : FilterInputStream(this) {
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (stopped()) throw IOException("Stopped")
                return super.read(b, off, len).also { if (it > 0) { done += it; onProgress((done.toFloat() / total).coerceAtMost(1f)) } }
            }
        }.buffered(BUFFER)
        if (!speech(language).isDirectory) whole(speech(language)) { target ->
            open("$SPEECH/sherpa-onnx-streaming-zipformer-${language.code}-kroko-2025-08-06.tar.bz2") { body ->
                unpack(Bzip2Input(body.counted()), language.sums, target)
            }
        }
        for (model in translations) if (!translation(model).isDirectory) whole(translation(model)) { target ->
            for ((file, part) in listOf("model.bin" to model.model, "pieces.spm" to model.pieces)) {
                open("$TRANSLATION/${part.first}") { body -> keep(GZIPInputStream(body.counted(), BUFFER), File(target, file), part.second) }
            }
        }
    }

    /** The folder only takes its name once it holds everything. */
    private fun whole(target: File, fill: (File) -> Unit) {
        val part = File(folder, "${target.name}$PART")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Cannot write in $folder")
        try {
            fill(part)
            if (!part.renameTo(target)) throw IOException("Cannot write ${target.name}")
        } finally { part.deleteRecursively() }
    }

    private fun open(url: String, read: (InputStream) -> Unit) = http.newCall(Request.Builder().url(url).build()).execute().use { answer ->
        if (!answer.isSuccessful) throw IOException("The download was refused: ${answer.code}")
        read(answer.body.byteStream())
    }

    internal companion object {
        private const val SPEECH = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
        private const val TRANSLATION = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data"
        private const val PIVOT = "en"
        private const val PART = ".part"
        private const val BUFFER = 64 * 1024
        private const val TAR_BLOCK = 512

        /** Made by tools/subtitles/translation_models.py. */
        val MODELS: List<TranslationModel> by lazy {
            CaptionParts::class.java.getResourceAsStream("/translation/models.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map { line ->
                val (pair, size, model, modelSum, pieces) = line.split('\t')
                TranslationModel(pair.substringBefore('-'), pair.substringAfter('-'), size.toLong(), model to modelSum, pieces to line.substringAfterLast('\t'))
            }
        }

        private fun model(from: String, to: String) = MODELS.firstOrNull { it.from == from && it.to == to }

        /** Writes the files of a tar archive that [sums] names into [target]; the others are left. All of them must be there. */
        fun unpack(archive: InputStream, sums: Map<String, String>, target: File) {
            val left = sums.toMutableMap()
            val header = ByteArray(TAR_BLOCK)
            while (left.isNotEmpty()) {
                DataInputStream(archive).readFully(header)
                val name = String(header, 0, 100, Charsets.ISO_8859_1).substringBefore('\u0000').substringAfterLast('/')
                val size = String(header, 124, 12, Charsets.ISO_8859_1).trim { it == '\u0000' || it == ' ' }.ifEmpty { "0" }.toLong(8)
                val blocks = (size + TAR_BLOCK - 1) / TAR_BLOCK * TAR_BLOCK
                val sum = left.remove(name)
                if (sum != null) { keep(Limited(archive, size), File(target, name), sum); skip(archive, blocks - size) }
                else if (header[0].toInt() == 0) throw IOException("${left.keys.first()} is not in the archive")
                else skip(archive, blocks)
            }
        }

        private fun skip(input: InputStream, count: Long) {
            val rest = Limited(input, count)
            val buffer = ByteArray(BUFFER)
            while (rest.read(buffer) >= 0) Unit
        }

        private fun keep(input: InputStream, target: File, sha256: String) {
            val digest = MessageDigest.getInstance("SHA-256")
            target.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw IOException("${target.name} is not the expected file")
        }
    }

    private class Limited(private val input: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0L) return -1
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw IOException("The archive is cut short")
            left -= n
            return n
        }
    }
}
