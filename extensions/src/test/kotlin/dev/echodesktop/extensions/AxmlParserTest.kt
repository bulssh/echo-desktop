package dev.echodesktop.extensions

import dev.echodesktop.extensions.axml.AxmlWriter
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.echodesktop.extensions.axml.AxmlFormatException
import dev.echodesktop.extensions.axml.AxmlParser
import dev.echodesktop.extensions.eapk.ExtensionManifest
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AxmlParserTest {
    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `parses manifest with utf8 and utf16 string pools`(utf8: Boolean) {
        val bytes = AxmlWriter(utf8).write(AxmlWriter.echoManifest())
        val manifest = ExtensionManifest.from(AxmlParser.parse(bytes))
        assertEquals("fixture", manifest.id)
        assertEquals(ExtensionType.MUSIC, manifest.type)
        assertEquals("dev.echodesktop.fixture.FixtureExtension", manifest.className)
        assertEquals(7L, manifest.versionCode)
        assertEquals("Test extension ✓ 日本語", manifest.description)
        assertEquals("https://example.org/repo", manifest.repoUrl)
    }

    @Test
    fun `typed values are rendered as strings`() {
        val doc = AxmlWriter.echoManifest(extra = listOf(AxmlWriter.meta("enabled", AxmlWriter.Bool(false))))
        val manifest = ExtensionManifest.from(AxmlParser.parse(AxmlWriter().write(doc)))
        assertEquals(false, manifest.enabledByDefault)
    }

    @Test
    fun `rejects non extension manifests`() {
        val doc = AxmlWriter.Node("manifest", emptyList(), listOf(AxmlWriter.Node("application", emptyList())))
        assertFailsWith<InvalidExtensionException> { ExtensionManifest.from(AxmlParser.parse(AxmlWriter().write(doc))) }
    }

    @Test
    fun `rejects unknown type, bad id and bad class name`() {
        listOf(
            AxmlWriter.echoManifest(type = "spyware"),
            AxmlWriter.echoManifest(id = "../../evil"),
            AxmlWriter.echoManifest(className = "Bad Class"),
        ).forEach { doc ->
            assertFailsWith<InvalidExtensionException> { ExtensionManifest.from(AxmlParser.parse(AxmlWriter().write(doc))) }
        }
    }

    @Test
    fun `rejects garbage, empty and oversized input`() {
        assertFailsWith<AxmlFormatException> { AxmlParser.parse(ByteArray(0)) }
        assertFailsWith<AxmlFormatException> { AxmlParser.parse("<manifest/>".toByteArray()) }
        assertFailsWith<AxmlFormatException> { AxmlParser.parse(ByteArray(AxmlParser.MAX_DOCUMENT_BYTES + 1)) }
    }

    @Test
    fun `fuzzing never throws anything but AxmlFormatException`() {
        val valid = AxmlWriter().write(AxmlWriter.echoManifest())
        val random = Random(42)
        repeat(20_000) {
            val mutated = valid.copyOf(if (random.nextInt(10) == 0) random.nextInt(valid.size) else valid.size)
            repeat(1 + random.nextInt(8)) {
                if (mutated.isNotEmpty()) mutated[random.nextInt(mutated.size)] = random.nextInt(256).toByte()
            }
            try {
                ExtensionManifest.from(AxmlParser.parse(mutated))
            } catch (_: AxmlFormatException) {
            } catch (_: InvalidExtensionException) {
            }
        }
    }
}
