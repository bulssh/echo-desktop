package dev.echodesktop.app

import java.io.File

/** Bench only: samples the running threads during the start-up (-Decho.startupProfile=<file>). */
internal object StartupSampler {
    @Volatile private var running = true

    fun start() {
        val out = System.getProperty("echo.startupProfile") ?: return
        val lines = StringBuilder()
        Thread({
            while (running) {
                val at = StartupTimer.sinceLaunch()
                for ((thread, stack) in Thread.getAllStackTraces()) {
                    if (thread === Thread.currentThread() || stack.isEmpty()) continue
                    if (thread.state != Thread.State.RUNNABLE && thread.name != "main" && !thread.name.startsWith("AWT-Event")) continue
                    lines.append(at).append('|').append(thread.name).append('|').append(thread.state).append('|')
                    stack.forEach { lines.append(it.className).append('.').append(it.methodName).append(':').append(it.lineNumber).append(';') }
                    lines.append('\n')
                }
                Thread.sleep(5)
            }
            File(out).writeText(lines.toString())
        }, "startup-sampler").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }

    fun stop() { running = false }
}
