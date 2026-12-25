package dev.echodesktop.app.ui.m3

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.ui.SharpText
import dev.echodesktop.app.ui.TextSize

/** Fonts of the Material 3 look (Google Sans Flex, SIL Open Font License, docs/THIRD-PARTY.md). */
object Flex {
    private fun font(name: String, weight: Int) =
        Font("material3-$name", Look::class.java.getResourceAsStream("/material3/$name.ttf")!!.use { it.readBytes() }, FontWeight(weight))

    /** Running text. */
    val Text: FontFamily by lazy { FontFamily(font("regular", 400), font("medium", 500), font("medium", 600), font("bold", 700), font("bold", 800)) }

    /** Titles, with rounded letter ends. */
    val Display: FontFamily by lazy { FontFamily(font("display", 800)) }
}

internal val Material3Typography: Typography by lazy {
    val t = Typography()
    fun TextStyle.text(size: TextUnit, weight: Int, line: Int) =
        copy(fontFamily = Flex.Text, fontSize = size, fontWeight = FontWeight(weight), letterSpacing = 0.sp, lineHeight = line.sp, platformStyle = SharpText)
    fun TextStyle.display(size: Int, line: Int) =
        copy(fontFamily = Flex.Display, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, lineHeight = line.sp, platformStyle = SharpText)
    val body = t.bodyLarge.text(TextSize.Body, 400, 22)
    val title = t.titleSmall.text(TextSize.Body, 700, 22)
    val small = t.labelSmall.text(TextSize.Small, 500, 16)
    t.copy(
        displayLarge = t.displayLarge.display(57, 64), displayMedium = t.displayMedium.display(45, 52), displaySmall = t.displaySmall.display(36, 44),
        headlineLarge = t.headlineLarge.display(45, 52), headlineMedium = t.headlineMedium.display(45, 52), headlineSmall = t.headlineSmall.display(28, 36),
        titleLarge = t.titleLarge.text(TextSize.Section, 700, 28), titleMedium = t.titleMedium.text(16.sp, 700, 24), titleSmall = title,
        bodyLarge = body, bodyMedium = body, bodySmall = t.bodySmall.text(TextSize.Detail, 400, 18),
        labelLarge = title, labelMedium = small, labelSmall = small,
    )
}
