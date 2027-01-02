package dev.echodesktop.app.voice

import dev.echodesktop.voice.Bzip2Input
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.Base64

class ListeningPartsTest {
    /** A tar archive with two files, packed by bzip2. */
    private val archive = Base64.getDecoder().decode(
        "QlpoOTFBWSZTWQ9s/3cAAwR/////////////////////////////////////////////wAH8AAJMABMAATAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABJgAJgACYAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAJMABMAATAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAj9VSmR6kbUPVP1JptTI0PQmmhpppiMyaj1NHpGamhk0aNGRoD1NNPUB5TI9QABiaAyAANDTQMmQYRppoGgBoBoA00AZGgZGmuyNle4mREkSRFfJdUkGwlgiIo8BZROiqiSKuioRSRKREaFbExE9StiTKCSLatDY1ubIt6nbKuC4tmbOuTaG0tqVC5roura12bYu7bVe29URRIEFjYbcvLcV6bkva+L63Nui/L+qVUyG8VW6quKEXqKySEU8SRCMTi5kIwKjirqZUX6bEbzWza1WRJSxRps1SRaYlSyrXgVBSYJvTe2DYRXN8YVvrfm/sMw7gGIcC4JiVDg1Q4RinCuGUmLXZjHDuIY1xLinFuMca45XuPY5bI5eIiIGPX+w3CK5XWCamUdjj6zk01Zcqwydy0RW2UWKp1fMMGgQWMa2VbZ9OtNvtyWZQn2c+ZESuZU0YXmk6fZxcFna4prjE6WiWq5RPWqmT1om82nOcc655z7oHQuidG6R0rpnTuoZJk2UdSyrqnVusda6517LMu7B2LsnZu0dq7Z27uHcu6d27x3rMO+d+8BmXgs08J4bxHivGZtnHjs6zzyHkvKeWz7QNC0TGvMaJ5rRvOaR57SvQei9J6b1Gmeq9Z672Hsvae29x7rTvee++B8L4nxvkah8r5nzvofS+p9b7Gpfa1T7n3vwfi/J+b9H6tWvmsZV+z902Nayj+H8v6f2/xrlLEQ17Xv9f82D/xdyRThQkA9s/3cA==",
    )

    @Test fun theVoiceIsTakenOutOfItsArchive() {
        val expected = ("la la la la ".repeat(40).toByteArray() + ByteArray(700) + ByteArray(256) { it.toByte() }).let { it + it + it }
        assertArrayEquals(expected, ListeningParts.tarEntry(Bzip2Input(archive.inputStream()), "/vocals.int8.onnx").readBytes())
    }

    @Test fun anArchiveCutShortIsRefused() {
        assertThrows(IOException::class.java) { ListeningParts.tarEntry(Bzip2Input(archive.copyOf(archive.size / 2).inputStream()), "/vocals.int8.onnx").readBytes() }
        assertThrows(IOException::class.java) { ListeningParts.tarEntry(Bzip2Input(archive.inputStream()), "/other").readBytes() }
    }

    @Test fun theLibraryIsTheOneOfThisVersion() {
        val version = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("onnxruntime = \"") }.substringAfter('"').substringBefore('"')
        assertTrue(ListeningParts.ONNX_RUNTIME.endsWith("/$version/onnxruntime-android-$version.aar"))
    }

    @Test fun aPhoneWithoutLibraryHasNoListening() = assertFalse(ListeningParts(File("none"), listOf("riscv64")).isSupported)

    /** With the network: ECHO_LISTENING=1. */
    @Test fun everythingIsFetched() {
        org.junit.Assume.assumeTrue(System.getenv("ECHO_LISTENING") != null)
        val folder = File(System.getProperty("java.io.tmpdir"), "listening-parts")
        val parts = ListeningParts(folder, listOf("arm64-v8a"))
        parts.remove()
        var last = 0f
        parts.fetch(okhttp3.OkHttpClient(), { false }) { last = it }
        println("Fetched $last ${folder.listFiles()!!.map { it.name to it.length() }}")
        assertTrue(parts.isComplete)
        parts.remove()
    }
}
