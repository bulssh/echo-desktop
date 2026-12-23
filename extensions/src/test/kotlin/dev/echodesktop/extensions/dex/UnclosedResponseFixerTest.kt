package dev.echodesktop.extensions.dex

import dev.echodesktop.shim.HttpResponses
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UnclosedResponseFixerTest {
    /** `static Headers <method>(Response r) { [r.close();] return r.headers(); }` */
    private fun api(className: String, method: String, closes: Boolean = false): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, className, null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, method, "(Lokhttp3/Response;)Lokhttp3/Headers;", null, null)
        mv.visitCode()
        if (closes) {
            mv.visitVarInsn(Opcodes.ALOAD, 0)
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "okhttp3/Response", "close", "()V", false)
        }
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "okhttp3/Response", "headers", "()Lokhttp3/Headers;", false)
        mv.visitInsn(Opcodes.ARETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun `the connection of a response read for its headers only is given back`() {
        val fixed = assertNotNull(UnclosedResponseFixer.fix(api("ext/DeezerApi", "getSid")))
        val loader = object : ClassLoader(HttpResponses::class.java.classLoader) {
            fun define() = defineClass("ext.DeezerApi", fixed, 0, fixed.size)
        }
        val getSid = loader.define().getMethod("getSid", Response::class.java)
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().addHeader("Set-Cookie", "sid=abc").body("{}".repeat(100)).build())
            server.start()
            val client = OkHttpClient()
            val response = client.newCall(Request.Builder().url(server.url("/")).build()).execute()
            assertEquals(0, client.connectionPool.idleConnectionCount())
            assertEquals("sid=abc", (getSid.invoke(null, response) as Headers)["Set-Cookie"])
            assertEquals(1, client.connectionPool.idleConnectionCount())
        }
    }

    @Test
    fun `other methods, and a version that closes the response, are left alone`() {
        assertNull(UnclosedResponseFixer.fix(api("ext/DeezerApi", "callApi")))
        assertNull(UnclosedResponseFixer.fix(api("ext/OtherApi", "getSid")))
        assertNull(UnclosedResponseFixer.fix(api("ext/DeezerApi", "getSid", closes = true)))
    }
}
