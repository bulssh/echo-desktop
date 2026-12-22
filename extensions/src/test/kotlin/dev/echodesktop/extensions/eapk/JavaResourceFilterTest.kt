package dev.echodesktop.extensions.eapk

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JavaResourceFilterTest {
    @Test
    fun `service registrations are kept, signatures and Android files are not`() {
        // Ktor (YouTube Music extension) finds its HTTP engine through ServiceLoader.
        assertTrue(EapkFile.isJavaResource("META-INF/services/io.ktor.client.HttpClientEngineContainer"))
        assertTrue(EapkFile.isJavaResource("some/resource.properties"))
        assertFalse(EapkFile.isJavaResource("META-INF/services/"))
        assertFalse(EapkFile.isJavaResource("META-INF/MANIFEST.MF"))
        assertFalse(EapkFile.isJavaResource("META-INF/CERT.RSA"))
        assertFalse(EapkFile.isJavaResource("META-INF/services/../../evil"))
        assertFalse(EapkFile.isJavaResource("classes.dex"))
        assertFalse(EapkFile.isJavaResource("res/layout/a.xml"))
        assertFalse(EapkFile.isJavaResource("AndroidManifest.xml"))
    }
}
