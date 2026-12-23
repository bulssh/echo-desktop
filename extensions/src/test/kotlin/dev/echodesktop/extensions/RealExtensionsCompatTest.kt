package dev.echodesktop.extensions

import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Compatibility check against real third-party `.eapk` files.
 *
 * Runs only when `ECHO_REAL_EXTENSIONS_DIR` points to a folder of `.eapk` files
 * (downloaded by CI, never committed).
 */
class RealExtensionsCompatTest {
    @TempDir
    lateinit var dir: File

    @TestFactory
    fun `real extensions load on the JVM`(): List<DynamicTest> {
        val source = System.getenv("ECHO_REAL_EXTENSIONS_DIR")?.let(::File)
        assumeTrue(source != null && source.isDirectory, "ECHO_REAL_EXTENSIONS_DIR not set")
        val files = source!!.listFiles { f -> f.extension == "eapk" || f.extension == "apk" }.orEmpty().sortedBy { it.name }
        assumeTrue(files.isNotEmpty(), "no extension files found")
        return files.map { file ->
            DynamicTest.dynamicTest(file.name) {
                // Extensions of the required compatibility set must load; the others are reported only.
                val required = System.getenv("ECHO_REQUIRED_EXTENSIONS").orEmpty().split(',')
                    .map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                val isRequired = required.isEmpty() || required.any { it in file.name.lowercase() }
                try {
                    check(file)
                } catch (e: Throwable) {
                    if (isRequired) throw e
                    println("  NOT COMPATIBLE (report only): $e")
                    val root = generateSequence(e) { it.cause }.last()
                    root.stackTrace.take(8).forEach { println("        at $it") }
                    if (root is InstantiationError) dumpInstantiation(dir, root)
                    if (root is NoSuchMethodError) dumpConstructors(root)
                }
            }
        }
    }

    private fun check(file: File) {
                val eapk = EapkFile.open(file)
                currentEapk = file
                val m = eapk.manifest
                println("${file.name}: id=${m.id} type=${m.type} class=${m.className} version=${m.version}")
                val folders = ExtensionFolders(File(dir, "${m.id}/files"), File(dir, "${m.id}/cache"), File(dir, "${m.id}/ext"))
                val (client, loader) = try {
                    ExtensionInstantiator(File(dir, "code")).instantiate(eapk, folders)
                } catch (e: Exception) {
                    println("  FAILED TO LOAD: " + generateSequence<Throwable>(e) { it.cause }.joinToString(" <- ") { it.toString() })
                    throw e
                }
                printPlatformReferences(File(dir, "code"), m.id)
                printClosedResponses(File(dir, "code"), m.id)
                loader.use {
                    // ffmpeg-kit (EchoDown) must initialise without its Android native library.
                    runCatching { Class.forName("com.arthenica.ffmpegkit.FFmpegKitConfig", false, loader) }.getOrNull()?.let { cls ->
                        Class.forName(cls.name, true, loader)
                        println("  ffmpeg-kit initialised with the desktop bridge")
                    }
                    client.setSettings(dev.echodesktop.core.settings.KeyValueStore(File(dir, "${m.id}.json")))
                    // Same start sequence as the application: providers, then onInitialize.
                    (client as? dev.brahmkshatriya.echo.common.providers.MusicExtensionsProvider)
                        ?.takeIf { it.requiredMusicExtensions.isEmpty() }?.setMusicExtensions(emptyList())
                    runBlocking { withTimeout(30_000) { client.onInitialize() } }
                    val settings = runBlocking { withTimeout(30_000) { client.getSettingItems() } }
                    println("  ${settings.size} setting item(s); interfaces=" +
                        client.javaClass.allInterfaces().joinToString { it.simpleName })
                    smoke(client)
                }
    }

    /** Diagnostic: shows where an abstract class is instantiated in the converted code. */
    private fun dumpInstantiation(dir: File, error: InstantiationError) {
        val frame = error.stackTrace.firstOrNull() ?: return
        dumpMethod(dir, frame.className, frame.methodName, error.message)
    }

    private var currentEapk: File? = null

    /** Diagnostic: constructors of the class named by a NoSuchMethodError, in the jar and in the dex. */
    private fun dumpConstructors(error: NoSuchMethodError) {
        val className = error.message?.substringBefore(':')?.trim() ?: return
        val internal = className.replace('.', '/')
        File(dir, "code").listFiles { f -> f.extension == "jar" }.orEmpty().forEach { jar ->
            java.util.zip.ZipFile(jar).use { zip ->
                val entry = zip.getEntry("$internal.class")
                println("        jar ${jar.name}: $internal present=${entry != null}")
                entry ?: return@use
                val cls = org.objectweb.asm.tree.ClassNode()
                org.objectweb.asm.ClassReader(zip.getInputStream(entry).readBytes()).accept(cls, 0)
                println("        access=0x${Integer.toHexString(cls.access)} super=${cls.superName} itf=${cls.interfaces}")
                cls.methods.forEach { println("          jar method 0x${Integer.toHexString(it.access)} ${it.name}${it.desc}") }
            }
        }
        val owner = "L$internal;"
        currentEapk?.let { EapkFile.open(it) }?.readDexFiles()?.forEachIndexed { i, dex ->
            com.googlecode.d2j.reader.MultiDexFileReader.open(dex).accept(object : com.googlecode.d2j.visitors.DexFileVisitor() {
                override fun visit(access: Int, name: String?, sup: String?, itf: Array<out String>?): com.googlecode.d2j.visitors.DexClassVisitor? {
                    if (name != owner) return null
                    println("        dex#$i class access=0x${Integer.toHexString(access)} super=$sup")
                    return object : com.googlecode.d2j.visitors.DexClassVisitor() {
                        override fun visitMethod(acc: Int, method: com.googlecode.d2j.Method): com.googlecode.d2j.visitors.DexMethodVisitor? {
                            println("          dex method 0x${Integer.toHexString(acc)} ${method.name}${method.desc}")
                            return null
                        }
                    }
                }
            })
        }
    }

    /** Diagnostic: prints the Dalvik object creations and calls of a method, before conversion. */
    private fun dumpDex(eapk: File?, className: String, methodName: String) {
        eapk ?: return
        val owner = "L" + className.replace('.', '/') + ";"
        EapkFile.open(eapk).readDexFiles().forEach { dex ->
            com.googlecode.d2j.reader.MultiDexFileReader.open(dex).accept(object : com.googlecode.d2j.visitors.DexFileVisitor() {
                override fun visit(access: Int, name: String?, sup: String?, itf: Array<out String>?): com.googlecode.d2j.visitors.DexClassVisitor? {
                    if (name != owner) return null
                    return object : com.googlecode.d2j.visitors.DexClassVisitor() {
                        override fun visitMethod(acc: Int, method: com.googlecode.d2j.Method): com.googlecode.d2j.visitors.DexMethodVisitor? {
                            if (method.name != methodName) return null
                            return object : com.googlecode.d2j.visitors.DexMethodVisitor() {
                                override fun visitCode() = object : com.googlecode.d2j.visitors.DexCodeVisitor() {
                                    override fun visitTypeStmt(op: com.googlecode.d2j.reader.Op, a: Int, b: Int, type: String) {
                                        println("          dex $op v$a $type")
                                    }
                                    override fun visitMethodStmt(op: com.googlecode.d2j.reader.Op, args: IntArray, m: com.googlecode.d2j.Method) {
                                        if (m.name == "<init>" || "sort" in m.name || "Comparator" in m.desc) {
                                            println("          dex $op ${args.joinToString { "v$it" }} ${m.owner}.${m.name}${m.desc}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            })
        }
    }

    /** Diagnostic: prints the type and call instructions of a converted method. */
    private fun dumpMethod(dir: File, className: String, methodName: String, alsoClass: String? = null) {
        File(dir, "code").listFiles { f -> f.extension == "jar" }.orEmpty().forEach { jar ->
            java.util.zip.ZipFile(jar).use { zip ->
                fun node(name: String) = zip.getEntry("$name.class")?.let { entry ->
                    org.objectweb.asm.tree.ClassNode().also {
                        org.objectweb.asm.ClassReader(zip.getInputStream(entry).readBytes()).accept(it, 0)
                    }
                }
                alsoClass?.replace('.', '/')?.let(::node)?.let { base ->
                    println("        ${base.name} access=0x${Integer.toHexString(base.access)} super=${base.superName} itf=${base.interfaces}")
                }
                val cls = node(className.replace('.', '/')) ?: return@use
                println("        ${cls.name} access=0x${Integer.toHexString(cls.access)} super=${cls.superName} itf=${cls.interfaces}")
                cls.methods.filter { it.name == methodName }.forEach { m ->
                    m.instructions.forEach { insn ->
                        when (insn) {
                            is org.objectweb.asm.tree.TypeInsnNode -> println("          op${insn.opcode} ${insn.desc}")
                            is org.objectweb.asm.tree.MethodInsnNode ->
                                println("          op${insn.opcode} ${insn.owner}.${insn.name}${insn.desc}")
                            is org.objectweb.asm.tree.FieldInsnNode -> println("          op${insn.opcode} ${insn.owner}.${insn.name}")
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    /**
     * Browses like a user would (search, open an album or playlist, resolve a track and its stream),
     * without an account. Network or login errors are expected for some sources; what matters
     * here are JVM errors (LinkageError, ClassCastException...) caused by the conversion.
     */
    private fun smoke(client: Any) {
        if (client !is dev.brahmkshatriya.echo.common.clients.SearchFeedClient) return
        fun <T> step(name: String, block: suspend () -> T): T? = try {
            runBlocking { withTimeout(45_000) { block() } }.also { println("    smoke $name: OK") }
        } catch (e: Throwable) {
            val root = generateSequence(e) { it.cause }.last()
            val jvm = generateSequence(e) { it.cause }.any { it is LinkageError || it is ClassCastException || it is AbstractMethodError }
            println("    smoke $name: ${if (jvm) "JVM ERROR" else "failed"}: $root")
            if (jvm) root.stackTrace.take(10).forEach { println("        at $it") }
            if (root is IncompatibleClassChangeError) {
                root.stackTrace.firstOrNull { it.classLoaderName?.startsWith("extension") == true }
                    ?.let {
                        dumpMethod(dir, it.className, it.methodName)
                        dumpDex(currentEapk, it.className, it.methodName)
                        // Spotify: the serializer object passed to kotlinx.serialization.
                        val serializer = "dev.brahmkshatriya.echo.extension.spotify.TokenManagerDesktop\$Secret\$\$serializer"
                        dumpDex(currentEapk, serializer, "<clinit>")
                        dumpMethod(dir, serializer, "<clinit>")
                    }
            }
            null
        }
        val shelves = step("search") {
            client.loadSearchFeed("music").getPagedData(null).pagedData.loadPage(null).data
        } ?: return
        val items = shelves.flatMap { shelf ->
            when (shelf) {
                is dev.brahmkshatriya.echo.common.models.Shelf.Item -> listOf(shelf.media)
                is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Items -> shelf.list
                is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Tracks -> shelf.list
                else -> emptyList()
            }
        }
        println("    smoke search returned ${items.size} item(s)")
        var tracks = items.filterIsInstance<dev.brahmkshatriya.echo.common.models.Track>()
        items.filterIsInstance<dev.brahmkshatriya.echo.common.models.Album>().firstOrNull()?.let { album ->
            if (client is dev.brahmkshatriya.echo.common.clients.AlbumClient) {
                val loaded = step("album") { client.loadAlbum(album) } ?: album
                step("album tracks") { client.loadTracks(loaded)?.getPagedData(null)?.pagedData?.loadPage(null)?.data }
                    ?.let { tracks = it + tracks }
            }
        }
        items.filterIsInstance<dev.brahmkshatriya.echo.common.models.Playlist>().firstOrNull()?.let { playlist ->
            if (client is dev.brahmkshatriya.echo.common.clients.PlaylistClient) {
                val loaded = step("playlist") { client.loadPlaylist(playlist) } ?: playlist
                step("playlist tracks") { client.loadTracks(loaded).getPagedData(null).pagedData.loadPage(null).data }
                    ?.let { tracks = tracks + it }
            }
        }
        val track = tracks.firstOrNull() ?: return
        if (client !is dev.brahmkshatriya.echo.common.clients.TrackClient) return
        val loaded = step("track") { client.loadTrack(track, false) } ?: return
        val streamable = loaded.servers.firstOrNull() ?: return println("    smoke: no stream")
        step("stream") { client.loadStreamableMedia(streamable, false) }
    }

    /** Lists the Android / ffmpeg-kit APIs used by the extension, to size the shims. */
    private fun printPlatformReferences(codeDir: File, id: String) {
        val refs = sortedSetOf<String>()
        codeDir.listFiles { f -> f.extension == "jar" && f.name.startsWith("$id-") }.orEmpty().forEach { jar ->
            java.util.zip.ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
                    val reader = org.objectweb.asm.ClassReader(zip.getInputStream(entry).readBytes())
                    reader.accept(object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        override fun visitMethod(a: Int, n: String?, d: String?, sig: String?, e: Array<out String>?) =
                            object : org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                override fun visitMethodInsn(op: Int, owner: String, name: String, desc: String, itf: Boolean) {
                                    if (owner.startsWith("android/") || owner.startsWith("com/arthenica/")) refs += "$owner.$name$desc"
                                }
                                override fun visitFieldInsn(op: Int, owner: String, name: String, desc: String) {
                                    if (owner.startsWith("android/") || owner.startsWith("com/arthenica/")) refs += "$owner.$name:$desc"
                                }
                            }
                    }, org.objectweb.asm.ClassReader.SKIP_DEBUG)
                }
            }
        }
        refs.forEach { println("  uses $it") }
    }

    /** Methods changed by UnclosedResponseFixer: none for Deezer means its code has changed. */
    private fun printClosedResponses(codeDir: File, id: String) {
        codeDir.listFiles { f -> f.extension == "jar" && f.name.startsWith("$id-") }.orEmpty().forEach { jar ->
            java.util.zip.ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { it.name.endsWith("/DeezerApi.class") }.forEach { entry ->
                    val cls = org.objectweb.asm.tree.ClassNode()
                    org.objectweb.asm.ClassReader(zip.getInputStream(entry).readBytes()).accept(cls, 0)
                    val fixed = cls.methods.filter { m ->
                        m.instructions.any { it is org.objectweb.asm.tree.MethodInsnNode && it.owner == "dev/echodesktop/shim/HttpResponses" }
                    }
                    println("  responses closed after their headers in ${cls.name}: ${fixed.map { it.name }}")
                }
            }
        }
    }

    private fun Class<*>.allInterfaces(): Set<Class<*>> =
        (interfaces.flatMap { setOf(it) + it.allInterfaces() } + (superclass?.allInterfaces() ?: emptySet())).toSet()
}
