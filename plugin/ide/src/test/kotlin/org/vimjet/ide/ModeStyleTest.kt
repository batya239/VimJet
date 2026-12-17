package org.vimjet.ide

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** The mode badge has to stay readable in light and dark themes. */
class ModeStyleTest {
    private fun luminance(rgb: Int): Double {
        fun channel(v: Int): Double { val c = v / 255.0; return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(rgb shr 16 and 0xFF) + 0.7152 * channel(rgb shr 8 and 0xFF) + 0.0722 * channel(rgb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun textIsReadableOnItsBadge() {
        for (s in ModeStyle.entries) {
            assertTrue("$s light", contrast(s.lightBackground, s.lightForeground) >= 4.5)
            assertTrue("$s dark", contrast(s.darkBackground, s.darkForeground) >= 4.5)
        }
    }

    @Test
    fun modesAreToldApartByColour() {
        assertTrue(ModeStyle.entries.map { it.lightBackground }.toSet().size == ModeStyle.entries.size)
        assertTrue(ModeStyle.entries.map { it.darkBackground }.toSet().size == ModeStyle.entries.size)
    }
}
