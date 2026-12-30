package org.battlo.freegrilly

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.battlo.freegrilly.ui.theme.DarkColorScheme
import org.battlo.freegrilly.ui.theme.DarkGrillyColors
import org.battlo.freegrilly.ui.theme.LightColorScheme
import org.battlo.freegrilly.ui.theme.LightGrillyColors
import org.junit.Assert.assertTrue
import org.junit.Test

class OrangeContrastTest {
    @Test
    fun orangeButtonsUseDarkTextWithAtLeastFourPointFiveToOneContrastInBothThemes() {
        for ((scheme, colors) in listOf(DarkColorScheme to DarkGrillyColors, LightColorScheme to LightGrillyColors)) {
            assertTrue(scheme.onPrimary.luminance() < scheme.primary.luminance())
            assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5f)
            assertTrue(colors.onEmberOrange.luminance() < colors.emberOrange.luminance())
            assertTrue(contrast(colors.onEmberOrange, colors.emberOrange) >= 4.5f)
            assertTrue(contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f)
        }
    }

    private fun contrast(first: Color, second: Color): Float {
        val a = first.luminance()
        val b = second.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }
}
