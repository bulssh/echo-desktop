package dev.echodesktop.app

import org.slf4j.LoggerFactory
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Ensures only one window runs per user. A second launch forwards its arguments
 * (an `echo://` link or a file to open) to the running instance through a loopback
 * socket protected by a random token, then exits.
 */
class SingleInstance(private val dir: File) : AutoCloseable {
    // Lazy: a launch that only hands its arguments to the running window must not pay for
    // setting up logging (the reopen path).
    private val log by lazy { LoggerFactory.getLogger(SingleInstance::class.java) }
    private var lock: FileLock? = null
    private var lockFile: RandomAccessFile? = null
    private var server: ServerSocket? = null
    private val portFile = File(dir, "instance.port")

    /** Returns true if this process is the primary instance. */
    fun tryAcquire(): Boolean {
        dir.mkdirs()
        val raf = RandomAccessFile(File(dir, "instance.lock"), "rw")
        val l = runCatching { raf.channel.tryLock() }.getOrNull()
        if (l == null) {
            raf.close()
            return false
        }
        lockFile = raf
        lock = l
        return true
    }

    /** Starts listening for arguments of later launches. */
    fun listen(onArgs: (List<String>) -> Unit) {
        val socket = ServerSocket()
        socket.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 4)
        server = socket
        val token = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        dev.echodesktop.core.util.AtomicFiles.write(portFile, "${socket.localPort}\n$token".toByteArray())
        Thread({
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                runCatching {
                    client.use { c ->
                        c.soTimeout = 3000
                        val reader = c.getInputStream().bufferedReader()
                        val received = reader.readLine().orEmpty()
                        if (!MessageDigest.isEqual(received.toByteArray(), token.toByteArray())) return@use
                        val args = generateSequence { reader.readLine() }.take(MAX_ARGS).map { it.take(MAX_ARG_LENGTH) }.toList()
                        onArgs(args)
                    }
                }.onFailure { log.debug("Ignored instance message: {}", it.message) }
            }
        }, "single-instance").apply { isDaemon = true }.start()
    }

    /** Sends [args] to the primary instance. Returns false if it cannot be reached. */
    fun forward(args: List<String>): Boolean = runCatching {
        val (port, token) = portFile.readText().lines().let { it[0].trim().toInt() to it[1].trim() }
        Socket(InetAddress.getLoopbackAddress(), port).use { s ->
            s.soTimeout = 3000
            val w = s.getOutputStream().bufferedWriter()
            w.write(token); w.newLine()
            // Ask the running window to come to the front even without arguments.
            (args.ifEmpty { listOf(FOCUS) }).forEach { w.write(it.replace('\n', ' ').replace('\r', ' ')); w.newLine() }
            w.flush()
        }
        true
    }.getOrElse {
        log.warn("Cannot reach the running instance", it)
        false
    }

    override fun close() {
        runCatching { server?.close() }
        runCatching { lock?.release() }
        runCatching { lockFile?.close() }
        portFile.delete()
    }

    companion object {
        const val FOCUS = DeepLinks.FOCUS
        private const val MAX_ARGS = 16
        private const val MAX_ARG_LENGTH = 4096
    }
}
