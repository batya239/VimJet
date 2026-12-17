package org.vimjet.ide

import com.intellij.openapi.wm.CustomStatusBarWidget
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import org.vimjet.engine.Keys
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JComponent

/** Paints the real status bar widget for every mode, in light and dark colours, and checks what was painted. */
class ModeWidgetTest : BasePlatformTestCase() {
    private fun widgetComponent(): JComponent =
        (VimModeWidgetFactory().createWidget(project) as CustomStatusBarWidget).component

    private fun paint(c: JComponent, bar: Color): BufferedImage {
        c.size = c.preferredSize
        UIUtil.uiTraverser(c).forEach { it.doLayout() }
        val scale = 3
        val img = BufferedImage(c.width * scale, 24 * scale, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = bar
        g.fillRect(0, 0, img.width, img.height)
        g.scale(scale.toDouble(), scale.toDouble())
        g.translate(0, (24 - c.height) / 2)
        c.paint(g)
        g.dispose()
        return img
    }

    private fun has(img: BufferedImage, rgb: Int): Boolean {
        for (y in 0 until img.height) for (x in 0 until img.width) if (img.getRGB(x, y) and 0xFFFFFF == rgb) return true
        return false
    }

    fun testBadgeIsPaintedInTheColourOfTheMode() {
        val service = VimJetService.getInstance()
        service.enabled = true
        myFixture.configureByText("a.txt", "<caret>one two three\n")
        val out = File(System.getProperty("vimjet.widgetPreviewDir") ?: "build/widget-preview").apply { mkdirs() }
        val steps = listOf(
            "" to ModeStyle.NORMAL, "i" to ModeStyle.INSERT, "<Esc>R" to ModeStyle.REPLACE, "<Esc>V" to ModeStyle.VISUAL,
            "<Esc>:" to ModeStyle.COMMAND, "<Esc>qq2d" to ModeStyle.NORMAL,
        )
        val wasDark = !JBColor.isBright()
        // Real themes define wildcard colours; the badge must not pick them up instead of its own.
        // (The look and feel keeps a theme's "*" section in this map; for a key that the theme does not define,
        // JBColor.namedColor takes the entry that the key ends with.)
        javax.swing.UIManager.put("*", hashMapOf<String, Any>("background" to Color(0x123456), "foreground" to Color(0x654321)))
        try {
            for (dark in listOf(false, true)) {
                JBColor.setDark(dark)
                val session = service.session(myFixture.editor)!!  // a new one after each off/on
                val bar = if (dark) Color(0x2B2D30) else Color(0xF7F8FA)
                val strips = ArrayList<BufferedImage>()
                for ((keys, style) in steps) {
                    session.handleKeys(Keys.parse(keys))
                    assertEquals(style, session.modeStyle())
                    val img = paint(widgetComponent(), bar)
                    assertTrue("$style badge colour, dark=$dark", has(img, if (dark) style.darkBackground else style.lightBackground))
                    strips += img
                }
                session.handleKeys(Keys.parse("<Esc>q"))
                service.enabled = false
                val off = paint(widgetComponent(), bar)
                assertTrue(has(off, if (dark) ModeStyle.OFF.darkBackground else ModeStyle.OFF.lightBackground))
                strips += off
                service.enabled = true
                val sheet = BufferedImage(strips.maxOf { it.width } + 24, strips.sumOf { it.height + 6 }, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                g.color = bar
                g.fillRect(0, 0, sheet.width, sheet.height)
                var y = 0
                for (s in strips) { g.drawImage(s, 12, y, null); y += s.height + 6 }
                g.dispose()
                ImageIO.write(sheet, "png", File(out, if (dark) "dark.png" else "light.png"))
            }
        } finally {
            javax.swing.UIManager.put("*", null)
            javax.swing.UIManager.put("*cache", null)
            JBColor.setDark(wasDark)
        }
    }
}
