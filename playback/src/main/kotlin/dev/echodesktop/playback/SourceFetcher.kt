package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Downloads a [Streamable.Source] to a file (used by the built-in downloader). */
class SourceFetcher(private val http: OkHttpClient, private val ffmpeg: FfmpegLocator = FfmpegLocator()) {

    /** Progress callback: bytes written, total bytes (0 when unknown). */
    fun interface Listener {
        fun onProgress(done: Long, total: Long)
    }

    suspend fun fetch(source: Streamable.Source, target: File, listener: Listener): File = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        try {
            when (source) {
                is Streamable.Source.Raw -> {
                    val provider = source.streamProvider ?: throw IOException("This stream cannot be downloaded")
                    val (stream, total) = provider.provide(0, -1)
                    stream.use { copy(it, part, total, listener) }
                }
                is Streamable.Source.Http -> {
                    if (source.decryption != null) throw IOException("Protected (DRM) streams cannot be downloaded")
                    when (source.type) {
                        Streamable.SourceType.Progressive -> httpDownload(source.request, part, listener)
                        else -> ffmpegDownload(source.request, part)
                    }
                }
            }
            if (part.length() == 0L) throw IOException("The downloaded file is empty")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IOException("Cannot write $target")
            target
        } finally {
            part.delete()
        }
    }

    private suspend fun httpDownload(request: NetworkRequest, part: File, listener: Listener) {
        Validation.requireHttpUrl(request.url)
        val body = request.body?.toRequestBody()
        val call = Request.Builder().url(request.url).headers(request.headers.toHeaders())
            .method(request.method.name, if (request.method == NetworkRequest.Method.GET) null else body)
            .build()
        http.newCall(call).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Server answered HTTP ${response.code}")
            val total = response.body.contentLength().coerceAtLeast(0)
            dev.echodesktop.core.util.DiskSpace.require(part, total)
            response.body.byteStream().use { copy(it, part, total, listener) }
        }
    }

    /** HLS / DASH: remuxed without re-encoding by ffmpeg when available. */
    private suspend fun ffmpegDownload(request: NetworkRequest, part: File) {
        Validation.requireHttpUrl(request.url)
        val exe = ffmpeg.find() ?: throw IOException("Downloading HLS/DASH streams needs ffmpeg. Put ffmpeg.exe next to Echo Desktop or in PATH.")
        val headers = request.headers.entries.joinToString("") { (k, v) ->
            require(!k.contains('\r') && !k.contains('\n') && !v.contains('\r') && !v.contains('\n')) { "Invalid header" }
            "$k: $v\r\n"
        }
        val args = buildList {
            add(exe.absolutePath); add("-nostdin"); add("-loglevel"); add("error"); add("-y")
            if (headers.isNotEmpty()) { add("-headers"); add(headers) }
            add("-i"); add(request.url); add("-vn"); add("-c"); add("copy"); add("-f"); add("mp4"); add(part.absolutePath)
        }
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        try {
            val output = process.inputStream.bufferedReader().readText().takeLast(2000)
            val code = process.waitFor()
            if (code != 0) throw IOException("ffmpeg failed ($code): $output")
        } finally {
            process.destroy()
        }
    }

    private suspend fun copy(input: InputStream, part: File, total: Long, listener: Listener) {
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        var lastReport = 0L
        part.outputStream().use { out ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                done += n
                if (done - lastReport > 256 * 1024) { listener.onProgress(done, total); lastReport = done }
            }
        }
        listener.onProgress(done, total)
    }
}

/** Finds an ffmpeg executable: next to the application, then in PATH. */
class FfmpegLocator(private val extraDirs: List<File> = defaultDirs()) {
    fun find(): File? {
        val names = if (isWindows) listOf("ffmpeg.exe") else listOf("ffmpeg")
        val dirs = extraDirs + System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.map(::File)
        return dirs.asSequence().flatMap { d -> names.asSequence().map { File(d, it) } }.firstOrNull { it.isFile && it.canExecute() }
    }

    companion object {
        private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", true)
        fun defaultDirs(): List<File> = listOfNotNull(System.getProperty("compose.application.resources.dir")?.let(::File))
    }
}

object Validation {
    fun requireHttpUrl(url: String) {
        val scheme = url.substringBefore(':').lowercase()
        require(scheme == "http" || scheme == "https") { "Only http(s) URLs can be downloaded" }
        require(url.none { it == '\r' || it == '\n' }) { "Invalid URL" }
    }
}
