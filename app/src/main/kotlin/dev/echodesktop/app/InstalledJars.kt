package dev.echodesktop.app

import org.slf4j.LoggerFactory
import java.io.File

/**
 * Java only accepts its start-up cache (app.aot) while every jar keeps the modification time it had
 * when the cache was made. Windows Installer stores local times: installed in another time zone than
 * the build's, or after a clock change, every jar is an hour or more off, the cache is refused and
 * each launch takes about three times as long. The build gives all jars one fixed time; it is put back here.
 */
internal object InstalledJars {
    private val log = LoggerFactory.getLogger(InstalledJars::class.java)

    /** Milliseconds since 1970, set by the build (app/build.gradle.kts); absent when run from the sources. */
    private val expected = System.getProperty("echo.jarTime")?.toLongOrNull()

    /** The next launch benefits from it: this one has already started without the cache. */
    fun restoreTimes() {
        val folder = System.getProperty("compose.application.resources.dir")?.let { File(it).parentFile } ?: return
        restoreTimes(folder, expected ?: return)
    }

    /** Returns how many files had another time. */
    fun restoreTimes(folder: File, time: Long): Int {
        val moved = folder.listFiles { f -> f.extension == "jar" && f.lastModified() != time }.orEmpty()
        if (moved.isEmpty()) return 0
        val failed = moved.count { !it.setLastModified(time) }
        if (failed > 0) log.warn("Start-up cache: the time of {} of {} files cannot be restored", failed, moved.size)
        else log.info("Start-up cache: time of {} files restored, faster from the next launch", moved.size)
        return moved.size
    }
}
