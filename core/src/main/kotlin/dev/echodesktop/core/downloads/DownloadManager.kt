package dev.echodesktop.core.downloads

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.DownloadClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Progress
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.lyrics.LrcFiles
import dev.echodesktop.core.lyrics.LyricsFetcher
import dev.echodesktop.core.security.SealedFiles
import dev.echodesktop.core.security.SecretCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import dev.echodesktop.core.telemetry.Telemetry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import dev.echodesktop.core.util.DiskSpace
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** State of one track download. */
@Serializable
data class DownloadTask(
    val id: String,
    val downloaderId: String,
    val context: DownloadContext,
    val status: Status = Status.Queued,
    val step: Step = Step.Waiting,
    val error: String? = null,
    val file: String? = null,
    val createdAt: Long = 0,
    /** Quality chosen by the user ([Streamable.quality] scale of the extension); null = downloader's choice. */
    val targetQuality: Int? = null,
    @kotlinx.serialization.Transient val progress: Progress = Progress(),
) {
    enum class Status { Queued, Running, Paused, Completed, Failed, Cancelled }
    enum class Step { Waiting, Loading, Downloading, Merging, Tagging, Moving, Done }

    val title: String get() = context.track.title
}

/** One quality a track can really be downloaded in, as the extension names it. */
data class DownloadQuality(val quality: Int, val label: String)

/** Contracts the download manager needs from the rest of the application. */
interface DownloadEnvironment {
    /** Enabled downloader extensions (misc extensions implementing [DownloadClient]), by priority. */
    suspend fun downloaders(): List<Extension<*>>
    /** Enabled music extension with this id, if any. */
    suspend fun musicExtension(id: String): Extension<*>?
    /** Enabled lyrics extensions, by priority: their lyrics are saved next to each download. */
    suspend fun lyricsExtensions(): List<Extension<*>> = emptyList()

    /** Asked for the times of the words when these extensions only have those of the lines; null: they are not looked for. */
    fun wordServices(): List<dev.echodesktop.core.lyrics.WordSource>? = null
}

/**
 * Port of Echo's downloader: asks a [DownloadClient] extension for the tracks of an item,
 * then for each track loads it, selects a server and sources, downloads, merges and tags,
 * and finally moves the file into the downloads folder. State survives restarts.
 */
class DownloadManager(
    private val env: DownloadEnvironment,
    private val events: AppEvents,
    private val stateFile: File,
    private val downloadsDir: File,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Encrypts the saved download list (tracks may carry extension tokens in request headers). */
    private val cipher: SecretCipher? = null,
    private val freeSpace: (File) -> Long? = DiskSpace::free,
) {
    private val log = LoggerFactory.getLogger(DownloadManager::class.java)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _tasks = MutableStateFlow(load())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    private val jobs = mutableMapOf<String, Job>()
    private val jobsLock = Mutex()
    private val saveLock = Mutex()
    private var semaphore: Semaphore? = null
    private var permits = 0

    /** Called after a track was downloaded (e.g. to rescan the local library). */
    var onCompleted: (suspend (File) -> Unit)? = null

    private fun load(): List<DownloadTask> = runCatching {
        val bytes = SealedFiles.readOrNull(stateFile, cipher) ?: return emptyList()
        json.decodeFromString<List<DownloadTask>>(bytes.decodeToString())
            // Interrupted downloads restart from the beginning.
            .map { if (it.status == DownloadTask.Status.Running) it.copy(status = DownloadTask.Status.Queued, step = DownloadTask.Step.Waiting) else it }
    }.getOrElse {
        log.warn("Cannot read download state, starting empty", it)
        runCatching { Files.move(stateFile.toPath(), File(stateFile.path + ".corrupt").toPath(), StandardCopyOption.REPLACE_EXISTING) }
        emptyList()
    }

    private suspend fun save() = saveLock.withLock {
        runCatching { SealedFiles.write(stateFile, json.encodeToString(_tasks.value).toByteArray(), cipher) }
            .onFailure { log.error("Cannot save download state", it) }
    }

    /** Restarts queued downloads after an application restart. */
    fun resume() {
        _tasks.value.filter { it.status == DownloadTask.Status.Queued }.forEach { start(it.id) }
    }

    /** Queues every track of [item] (a track, album, playlist...) for download. */
    /**
     * The qualities [item] can be downloaded in (for an album or playlist: those of its first
     * track), best first. Only what the extension really offers for this track is listed.
     */
    suspend fun availableQualities(extensionId: String, item: EchoMediaItem): List<DownloadQuality> {
        val music = env.musicExtension(extensionId) ?: return emptyList()
        val first = item as? Track ?: run {
            val downloader = env.downloaders().firstOrNull() ?: return emptyList()
            downloader.getAs<DownloadClient, List<DownloadContext>> { getDownloadTracks(extensionId, item, null) }
                .getOrNull()?.firstOrNull()?.track ?: return emptyList()
        }
        val track = music.getAs<TrackClient, Track> { loadTrack(first, true) }.getOrElse { events.errors.emit(it); return emptyList() }
        val servers = track.servers.filter { it.type == Streamable.MediaType.Server }
        val options = if (servers.size > 1) {
            servers.map { DownloadQuality(it.quality, it.title ?: "${it.quality}") }
        } else {
            val server = servers.singleOrNull() ?: return emptyList()
            val media = music.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(server, true) }.getOrNull()
            (media as? Streamable.Media.Server)?.sources.orEmpty().filterNot { it.isLive || it.isVideo }
                .map { DownloadQuality(it.quality, it.title ?: "${it.quality}") }
                .ifEmpty { listOf(DownloadQuality(server.quality, server.title ?: "${server.quality}")) }
        }
        return options.distinctBy { it.quality }.sortedByDescending { it.quality }
    }

    fun enqueue(extensionId: String, item: EchoMediaItem, context: EchoMediaItem? = null, targetQuality: Int? = null) = scope.launch {
        val downloader = env.downloaders().firstOrNull() ?: run {
            events.errors.emit(NoDownloaderException())
            return@launch
        }
        val contexts = downloader.getAs<DownloadClient, List<DownloadContext>> { getDownloadTracks(extensionId, item, context) }
            .getOrElse { events.errors.emit(it); return@launch }
        val now = clock()
        val existing = _tasks.value.filter { it.status != DownloadTask.Status.Failed && it.status != DownloadTask.Status.Cancelled }
            .map { it.context.extensionId to it.context.track.id }.toSet()
        val added = contexts.filter { (it.extensionId to it.track.id) !in existing }.map {
            DownloadTask(UUID.randomUUID().toString(), downloader.id, it, createdAt = now, targetQuality = targetQuality)
        }
        log.info("Download requested from {}: {} track(s), {} new", extensionId, contexts.size, added.size)
        Telemetry.event("download.requested") {
            this["source"] = extensionId; this["tracks"] = contexts.size; this["added"] = added.size; this["quality"] = targetQuality
        }
        added.forEach { note(null, it) }
        if (added.isEmpty()) return@launch
        _tasks.update { it + added }
        save()
        added.forEach { start(it.id) }
    }

    fun cancel(id: String) = scope.launch {
        log.debug("Download {} cancelled", id)
        jobsLock.withLock { jobs.remove(id) }?.cancel()
        updateTask(id) { if (it.status == DownloadTask.Status.Completed) it else it.copy(status = DownloadTask.Status.Cancelled) }
    }

    /** Stops a waiting or running download; [retry] (resume) starts it again from the beginning. */
    fun pause(id: String) = scope.launch {
        log.debug("Download {} paused", id)
        jobsLock.withLock { jobs.remove(id) }?.cancel()
        updateTask(id) { if (it.status == DownloadTask.Status.Queued || it.status == DownloadTask.Status.Running) it.copy(status = DownloadTask.Status.Paused) else it }
    }

    /** Bulk actions of the downloads page, on the selected tasks (or every task). */
    fun pauseAll(ids: Collection<String>) = ids.forEach { pause(it) }
    fun cancelAll(ids: Collection<String>) = ids.forEach { cancel(it) }
    fun retryAll(ids: Collection<String>) {
        val retriable = _tasks.value.filter { it.id in ids && it.status != DownloadTask.Status.Completed && it.status != DownloadTask.Status.Running }
        log.info("Retrying {} download(s)", retriable.size)
        retriable.forEach { retry(it.id) }
    }
    fun removeAll(ids: Collection<String>) = ids.forEach { remove(it) }

    fun retry(id: String) = scope.launch {
        // A finished job may still be unregistering itself.
        jobsLock.withLock { jobs.remove(id) }?.cancelAndJoin()
        updateTask(id) { it.copy(status = DownloadTask.Status.Queued, step = DownloadTask.Step.Waiting, error = null) }
        start(id)
    }

    /** Removes the entry from the list; the downloaded file is kept unless [deleteFile]. */
    fun remove(id: String, deleteFile: Boolean = false) = scope.launch {
        jobsLock.withLock { jobs.remove(id) }?.cancel()
        val task = _tasks.value.find { it.id == id }
        if (deleteFile) task?.file?.let { path ->
            val f = File(path)
            // Only delete files we created inside the downloads folder.
            if (f.canonicalPath.startsWith(downloadsDir.canonicalPath + File.separator)) {
                f.delete()
                LrcFiles.sidecar(f).delete()
            }
        }
        _tasks.update { list -> list.filterNot { it.id == id } }
        save()
    }

    fun clearFinished() = scope.launch {
        _tasks.update { list -> list.filter { it.status in ACTIVE } }
        save()
    }

    /** When each download entered its current state, to time every phase. */
    private val since = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun note(before: DownloadTask?, after: DownloadTask) {
        if (before?.status == after.status && before.step == after.step) return
        val now = System.nanoTime()
        val entered = since.put(after.id, now)
        Telemetry.event("download.state") {
            downloadId = after.id
            track(after.context.extensionId, after.context.track)
            durationMs = entered?.let { (now - it) / 1_000_000 }
            ok = if (after.status == DownloadTask.Status.Failed) false else null
            message = after.error
            this["status"] = after.status.name
            this["step"] = after.step.name
            this["previous"] = before?.let { "${it.status.name}/${it.step.name}" }
            this["file"] = after.file
            this["quality"] = after.targetQuality
            this["size_bytes"] = after.file?.let { File(it).length() } ?: before?.progress?.progress?.takeIf { it > 0 }
        }
        if (after.status == DownloadTask.Status.Completed) {
            Telemetry.preference("download", true, after.context.extensionId, after.context.track)
        }
    }

    private suspend fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.value.find { it.id == id }?.let { note(it, transform(it)) }
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
        save()
    }

    private fun setProgress(id: String, progress: Progress) {
        _tasks.update { list -> list.map { if (it.id == id) it.copy(progress = progress) else it } }
    }

    private fun start(id: String) {
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { run(id) }
        scope.launch {
            jobsLock.withLock {
                if (jobs[id]?.isActive == true) return@launch
                jobs[id] = job
            }
            job.start()
        }
    }

    private suspend fun semaphoreFor(downloader: Extension<*>): Semaphore {
        val wanted = downloader.getAs<DownloadClient, Int> { concurrentDownloads }.getOrDefault(2).coerceIn(1, 8)
        return jobsLock.withLock {
            semaphore?.takeIf { permits == wanted } ?: Semaphore(wanted).also { semaphore = it; permits = wanted }
        }
    }

    private suspend fun run(id: String) {
        val task = _tasks.value.find { it.id == id } ?: return
        val downloader = env.downloaders().find { it.id == task.downloaderId } ?: env.downloaders().firstOrNull()
        if (downloader == null) {
            updateTask(id) { it.copy(status = DownloadTask.Status.Failed, error = NoDownloaderException().message) }
            return
        }
        semaphoreFor(downloader).withPermit {
            try {
                updateTask(id) { it.copy(status = DownloadTask.Status.Running, step = DownloadTask.Step.Loading, error = null) }
                val started = clock()
                log.debug("Download {} started with {}", task.id, downloader.id)
                val file = process(id, task, downloader)
                log.info("Download {} done in {} s ({} KB)", task.id, (clock() - started) / 1000, file.length() / 1024)
                updateTask(id) { it.copy(status = DownloadTask.Status.Completed, step = DownloadTask.Step.Done, file = file.absolutePath) }
                runCatching { onCompleted?.invoke(file) }.onFailure { log.warn("Post-download hook failed", it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log.warn("Download {} failed", task.title, e)
                updateTask(id) { it.copy(status = DownloadTask.Status.Failed, error = e.message ?: e.javaClass.simpleName) }
                events.errors.emit(DownloadFailedException(task.title, e))
            }
        }
        val self = currentCoroutineContext()[Job]
        jobsLock.withLock { if (jobs[id] === self) jobs.remove(id) }
    }

    private suspend fun process(id: String, task: DownloadTask, downloader: Extension<*>): File {
        DiskSpace.require(downloadsDir, free = freeSpace(downloadsDir))
        val music = env.musicExtension(task.context.extensionId)
            ?: throw IllegalStateException("The extension '${task.context.extensionId}' is disabled or not installed")
        val track = music.getAs<TrackClient, Track> { loadTrack(task.context.track, true) }.getOrThrow()
        val context = task.context.copy(track = track)
        val progress = MutableStateFlow(Progress())
        val watcher = scope.launch { progress.collect { setProgress(id, it) } }
        val produced = mutableListOf<File>()
        try {
            val target = task.targetQuality
            val audioServers = track.servers.filter { it.type == Streamable.MediaType.Server }
            val streamable = if (target != null && audioServers.size > 1) {
                closestQuality(audioServers, target) { it.quality }
            } else {
                downloader.getAs<DownloadClient, Streamable> { selectServer(context) }.getOrThrow()
            }
            val media = music.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(streamable, true) }.getOrThrow()
            val server = media as? Streamable.Media.Server ?: error("The selected stream is not audio")
            val audioSources = server.sources.filterNot { it.isLive || it.isVideo }
            val sources = if (target != null && audioSources.size > 1 && !server.merged) {
                listOf(closestQuality(audioSources, target) { it.quality })
            } else {
                downloader.getAs<DownloadClient, List<Streamable.Source>> { selectSources(context, server) }.getOrThrow()
            }
            require(sources.isNotEmpty()) { "No source to download" }
            updateTask(id) { it.copy(step = DownloadTask.Step.Downloading) }
            val files = sources.map { source ->
                downloader.getAs<DownloadClient, File> { download(progress, context, source) }.getOrThrow().also(produced::add)
            }
            val merged = if (files.size > 1) {
                updateTask(id) { it.copy(step = DownloadTask.Step.Merging) }
                downloader.getAs<DownloadClient, File> { merge(progress, context, files) }.getOrThrow().also(produced::add)
            } else files.single()
            updateTask(id) { it.copy(step = DownloadTask.Step.Tagging) }
            val tagged = downloader.getAs<DownloadClient, File> { tag(progress, context, merged) }.getOrThrow().also(produced::add)
            updateTask(id) { it.copy(step = DownloadTask.Step.Moving) }
            return moveIntoDownloads(tagged, context).also { saveLyrics(it, context) }
        } catch (e: Throwable) {
            // Failed or cancelled: remove the temporary files so a full disk does not get fuller.
            // Files already inside the downloads folder are never deleted here.
            val root = downloadsDir.canonicalPath + File.separator
            produced.distinct().filter { it.isFile && !it.canonicalPath.startsWith(root) }.forEach { f ->
                if (!f.delete()) log.debug("Cannot delete temporary file {}", f.name)
            }
            throw e
        } finally {
            watcher.cancel()
        }
    }

    /** Saves the track's lyrics (synced when possible) next to the file, for offline use. Never fails the download. */
    private suspend fun saveLyrics(audio: File, context: DownloadContext) {
        try {
            if (LrcFiles.sidecar(audio).isFile) return
            val sources = LyricsFetcher.preferred(env.lyricsExtensions())
            if (sources.isEmpty()) { log.debug("No lyrics extension enabled: no lyrics saved for {}", audio.name); return }
            val lines = LyricsFetcher.fetch(sources, context.extensionId, context.track, wantTimed = true)
            val services = env.wordServices()
            val found = if (lines == null || services == null) lines else LyricsFetcher.withWords(lines, sources, services, context.extensionId, context.track) ?: lines
            if (found == null) { log.info("No lyrics found for \"{}\"", context.track.title); return }
            LrcFiles.write(audio, found.lines, found.words)
            log.info("Lyrics saved for \"{}\" from {} ({}, {} lines)", context.track.title, found.source,
                if (found.timed) "synced" else "plain", found.lines.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.warn("Cannot save the lyrics of {}", audio.name, e)
        }
    }

    /** Files already inside the downloads folder stay where the downloader put them. */
    private fun moveIntoDownloads(file: File, context: DownloadContext): File {
        require(file.isFile) { "The downloader did not produce a file" }
        val root = downloadsDir.canonicalFile
        if (file.canonicalPath.startsWith(root.path + File.separator)) return file
        val folder = File(root, FileNames.safe(context.context?.title ?: context.track.album?.title ?: "Singles"))
        folder.mkdirs()
        val ext = file.extension.takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: "audio"
        val base = FileNames.safe(listOfNotNull(context.sortOrder?.let { "%02d".format(it + 1) }, context.track.title).joinToString(" - "))
        var target = File(folder, "$base.$ext")
        var n = 2
        while (target.exists()) target = File(folder, "$base ($n).$ext").also { n++ }
        Files.move(file.toPath(), target.toPath())
        return target
    }

    companion object {
        /** Tasks that are not finished: kept by "Clear finished". */
        val ACTIVE = setOf(DownloadTask.Status.Queued, DownloadTask.Status.Running, DownloadTask.Status.Paused)
    }
}

class NoDownloaderException : Exception("No downloader extension is enabled. Install one, or enable the built-in downloader.")
class DownloadFailedException(title: String, cause: Throwable) : Exception("Download of \"$title\" failed: ${cause.message}", cause)

/** Makes names safe for Windows file systems. */
object FileNames {
    private val reserved = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

    fun safe(name: String, maxLength: Int = 80): String {
        var s = name.map { c -> if (c < ' ' || c in "<>:\"/\\|?*") '_' else c }.joinToString("").trim().trimEnd('.', ' ')
        if (s.isEmpty()) s = "_"
        if (s.substringBefore('.').uppercase() in reserved) s = "_$s"
        if (s.length > maxLength) {
            // Do not cut a surrogate pair in half.
            var end = maxLength
            if (Character.isHighSurrogate(s[end - 1])) end--
            s = s.substring(0, end).trimEnd('.', ' ')
        }
        return s
    }

}

/** The best item not above [target], or the lowest one when all are above (never fails on a non-empty list). */
internal fun <T> closestQuality(items: List<T>, target: Int, quality: (T) -> Int): T =
    items.filter { quality(it) <= target }.maxByOrNull(quality) ?: items.minBy(quality)
