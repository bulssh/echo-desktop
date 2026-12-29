package dev.echodesktop.app

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.clearSkikoComposeImplementation
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

class AppIconTest {
    /** As at the start of Echo: the icon is made before Compose has set up its drawing. */
    @OptIn(InternalComposeUiApi::class)
    @Test
    fun `the icon of both looks is made before the first window`() {
        clearSkikoComposeImplementation()
        try {
            for (material3 in listOf(true, false)) {
                val picture = AppIcon.picture(material3)
                val pixels = picture.toPixelMap()
                assertTrue(pixels[picture.width / 2, picture.height / 2].alpha > 0.9f, "empty icon, material3=$material3")
            }
        } finally {
            registerSkikoComposeImplementation()
        }
    }
}
