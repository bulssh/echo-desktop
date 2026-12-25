package dev.echodesktop.app

import dev.echodesktop.core.util.AtomicFiles
import dev.echodesktop.platformwindows.WindowsResources
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/**
 * Archive of the classes the application loads, already parsed and linked, which Java maps in memory
 * at launch (class data sharing). It only works for the exact files it was made from, at the path where
 * they are, so it is made here, once per installed version, by a separate low-priority Java process.
 * The build only ships the list of the classes. Until it is ready, Echo starts without it.
 */
internal class StartupArchive(private val app: File, private val version: String, private val javaHome: File) {
    private val log = LoggerFactory.getLogger(StartupArchive::class.java)
    private val classes = File(app, "startup.classes")
    private val archive = File(app, "app.jsa")

    /** Version whose archive has been attempted. Without an archive it failed, and is not tried at every launch. */
    private val attempted = File(app, "startup.version")

    /** [accepted]: whether Java uses an archive in this launch. Takes several seconds of work when one must be made. */
    fun prepare(accepted: Boolean, classpath: String) {
        val java = File(javaHome, "bin/java.exe")
        val config = app.listFiles { f -> f.extension == "cfg" }?.singleOrNull() ?: return
        if (!classes.isFile || !java.isFile) return
        val enabled = OPTION in config.readText(Charsets.ISO_8859_1)
        if (enabled && accepted && archive.isFile) return
        if (attempted.isFile && attempted.readText() == version) {
            if (enabled) {
                // Refused although made here: without the option, Java at least uses its own archive.
                log.warn("Start-up archive refused by Java, no longer used")
                write(config, enable = false)
                archive.delete()
            }
            // Still there without the option: the same version was installed again, which needs a new one.
            if (!archive.isFile) return
        }
        val started = System.nanoTime()
        app.listFiles { f -> f.name.startsWith(PARTIAL) }?.forEach(File::delete) // An interrupted attempt.
        val partial = File(app, PARTIAL + ProcessHandle.current().pid())
        stopOrphans(java)
        val made = dump(java, config, classpath, partial)
        if (closing) return // Stopped half-way: to be made again at the next launch.
        if (made) Files.move(partial.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING) else archive.delete()
        attempted.writeText(version)
        if (made != enabled) write(config, enable = made)
        if (made) {
            log.info("Start-up archive ready for the next launch ({} MB, {} s)", archive.length() shr 20, TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started))
        }
    }

    /** Of an Echo that was killed. Nothing else runs this [java]: the application has its own launcher. */
    private fun stopOrphans(java: File) {
        ProcessHandle.allProcesses().filter { it.info().command().orElse("").equals(java.path, ignoreCase = true) }.forEach {
            log.info("Stopping an archive left in progress by a previous launch")
            it.destroyForcibly()
        }
    }

    @Volatile private var closing = false

    private fun dump(java: File, config: File, classpath: String, target: File): Boolean {
        val output = File(app, "$PARTIAL.log")
        val process = ProcessBuilder(command(java, config, classpath, target)).directory(app).redirectErrorStream(true).redirectOutput(output).start()
        WindowsResources.lowerPriority(process.pid())
        // Echo closes: the work goes with it, or two of them would run side by side at the next launch.
        val stop = Thread { closing = true; process.destroyForcibly() }
        Runtime.getRuntime().addShutdownHook(stop)
        val ended = process.waitFor(LIMIT_MINUTES, TimeUnit.MINUTES)
        if (closing) return false
        runCatching { Runtime.getRuntime().removeShutdownHook(stop) }
        if (!ended) process.destroyForcibly().waitFor()
        val made = ended && process.exitValue() == 0 && target.isFile
        if (!made) {
            log.warn("Start-up archive not made ({}): {}", if (ended) process.exitValue() else "too long", output.readLines().takeLast(5).joinToString(" / "))
            target.delete()
        }
        output.delete()
        return made
    }

    /**
     * Same options of the virtual machine and of its modules as the application: Java refuses an archive made with
     * others. With AOTClassLinking the classes and the lambdas are also linked in advance, not at their first use.
     */
    internal fun command(java: File, config: File, classpath: String, target: File): List<String> {
        val options = config.readLines(Charsets.ISO_8859_1).map { it.removePrefix("java-options=") }
            .filter { (it.startsWith("-XX:") && !it.startsWith("-XX:SharedArchiveFile")) || it.startsWith("--add-") }
        return listOf(java.path) + options +
            listOf("-Xshare:dump", "-XX:+AOTClassLinking", "-XX:SharedClassListFile=${classes.path}", "-XX:SharedArchiveFile=${target.path}", "-cp", classpath)
    }

    /** The launcher reads its options in this file: replaced in one step, and only by a line of plain letters. */
    internal fun write(config: File, enable: Boolean) {
        val lines = config.readLines(Charsets.ISO_8859_1).filter { it != OPTION }.toMutableList()
        val section = lines.indexOf("[JavaOptions]")
        if (enable) {
            if (section < 0) return
            lines.add(section + 1, OPTION)
        }
        AtomicFiles.write(config, lines.joinToString(System.lineSeparator(), postfix = System.lineSeparator()).toByteArray(Charsets.ISO_8859_1))
    }

    companion object {
        const val OPTION = "java-options=-XX:SharedArchiveFile=\$APPDIR\\app.jsa"
        private const val PARTIAL = "app.jsa.partial"
        private const val LIMIT_MINUTES = 5L

        /** Whether Java uses a class archive in this launch: the one made here, or its own while there is none. */
        fun inUse() = System.getProperty("java.vm.info").orEmpty().contains("sharing")

        /** After the start-up, so as not to slow it down. Does nothing when run from the sources. */
        fun prepareLater() {
            val app = System.getProperty("compose.application.resources.dir")?.let { File(it).parentFile } ?: return
            Thread({
                Thread.sleep(DELAY_MS)
                runCatching {
                    StartupArchive(app, AppInfo.VERSION, File(System.getProperty("java.home")))
                        .prepare(inUse(), System.getProperty("java.class.path"))
                }.onFailure { LoggerFactory.getLogger(StartupArchive::class.java).warn("Cannot prepare the start-up archive", it) }
            }, "startup-archive").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        }

        private const val DELAY_MS = 15_000L
    }
}
