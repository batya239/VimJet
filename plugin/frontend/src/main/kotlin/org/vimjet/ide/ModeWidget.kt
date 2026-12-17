package org.vimjet.ide

import com.intellij.ide.ui.UISettings
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.CustomStatusBarWidget
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.openapi.wm.WindowManager
import com.intellij.ui.JBColor
import com.intellij.util.ui.GraphicsUtil
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * The colours of the mode badge in the status bar: a soft tint of the mode's hue behind text of the same hue.
 * Each colour is given for light and for dark themes as 0xRRGGBB; the text has a contrast of at least 4.5:1 on its
 * badge in both. A theme can override any of them with the keys "VimJet.ModeBadge.<name>Background" and
 * "VimJet.ModeBadge.<name>Foreground" (name: normal, insert, visual, replace, command, off).
 *
 * The keys must not end in ".background" or ".foreground": for an unknown key the platform falls back to the theme's
 * wildcard "*.background" / "*.foreground", which would give every mode the same plain colours.
 */
enum class ModeStyle(
    private val key: String,
    val lightBackground: Int, val lightForeground: Int,
    val darkBackground: Int, val darkForeground: Int,
) {
    NORMAL("normal", 0xDFEAFF, 0x2456C8, 0x2B3F66, 0xA9C4FF),   // blue: the resting state
    INSERT("insert", 0xD9F2DE, 0x18702F, 0x27472E, 0x9EDDA6),   // green: typing goes into the text
    VISUAL("visual", 0xECE2FF, 0x6A3CC8, 0x43305F, 0xCDB2F8),   // purple: a selection is active
    REPLACE("replace", 0xFFE0E0, 0xB92D3B, 0x5A2C2F, 0xFFB0B0), // red: typing overwrites
    COMMAND("command", 0xFFEDC2, 0x855600, 0x54421C, 0xF2D08A), // amber: the command line has the keys
    OFF("off", 0xE6E7EC, 0x5A5D6B, 0x3A3C41, 0xA4A7AF);         // grey: emulation switched off

    val background: Color = JBColor.namedColor("VimJet.ModeBadge.${key}Background", JBColor(lightBackground, darkBackground))
    val foreground: Color = JBColor.namedColor("VimJet.ModeBadge.${key}Foreground", JBColor(lightForeground, darkForeground))
}

/** Status bar widget showing the mode of the selected editor. */
class VimModeWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = ID
    override fun getDisplayName(): String = "VimJet Mode"
    override fun isAvailable(project: Project): Boolean = true
    override fun createWidget(project: Project): StatusBarWidget = VimModeWidget(project)
    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true

    companion object { const val ID = "VimJetMode" }
}

/** The mode as a coloured badge, followed in plain text by the recording register and the keys typed so far. */
internal class VimModeWidget(private val project: Project) : CustomStatusBarWidget {
    private val badge = ModeBadge()
    private val detail = JLabel().apply { foreground = UIUtil.getContextHelpForeground() }
    private val panel = JPanel(GridBagLayout()).apply {
        isOpaque = false
        border = JBUI.Borders.empty(0, 6)
        toolTipText = "VimJet mode"
        val c = GridBagConstraints()
        add(badge, c)
        c.insets = JBUI.insetsLeft(6)
        add(detail, c)
    }

    init { refresh() }

    override fun ID(): String = VimModeWidgetFactory.ID
    override fun getComponent(): JComponent = panel

    override fun install(statusBar: StatusBar) {
        // another tab can be in another mode
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun selectionChanged(event: FileEditorManagerEvent) = refresh()
        })
    }

    fun refresh() {
        val state = currentState()
        val font = JBUI.CurrentTheme.StatusBar.font()
        badge.show(state?.label ?: "", state?.style ?: ModeStyle.OFF, font.deriveFont(Font.BOLD, font.size2D - 1f))
        badge.isVisible = state != null
        detail.font = font
        detail.text = state?.detail ?: ""
        detail.isVisible = !state?.detail.isNullOrEmpty()
        panel.revalidate()
        panel.repaint()
    }

    private class State(val label: String, val style: ModeStyle, val detail: String)

    /** Null when there is nothing to show: no editor with Vim keys is selected. */
    private fun currentState(): State? {
        val service = VimJetService.getInstance()
        if (!service.enabled) return State("VIMJET OFF", ModeStyle.OFF, "")
        if (project.isDisposed) return null
        val editor = FileEditorManager.getInstance(project).selectedTextEditor ?: return null
        val session = service.session(editor) ?: return null
        return State(session.modeLabel().uppercase(), session.modeStyle(), session.statusDetail())
    }

    companion object {
        /** Shows the current state of the selected editor in the widget of [project], if it has one. */
        fun refresh(project: Project) {
            if (project.isDisposed) return
            (WindowManager.getInstance().getStatusBar(project)?.getWidget(VimModeWidgetFactory.ID) as? VimModeWidget)?.refresh()
        }
    }
}

/** A rounded, tinted label. */
private class ModeBadge : JComponent() {
    private var text = ""
    private var style = ModeStyle.NORMAL

    fun show(text: String, style: ModeStyle, font: Font) {
        this.text = text
        this.style = style
        this.font = font
    }

    override fun getPreferredSize(): Dimension {
        val fm = getFontMetrics(font)
        return Dimension(fm.stringWidth(text) + 2 * JBUI.scale(7), fm.height + 2 * JBUI.scale(1))
    }

    override fun getMinimumSize(): Dimension = preferredSize

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as java.awt.Graphics2D
        try {
            GraphicsUtil.setupAAPainting(g2)
            g2.color = style.background
            val arc = JBUI.scale(8)
            g2.fillRoundRect(0, 0, width, height, arc, arc)
            UISettings.setupAntialiasing(g2)
            g2.font = font
            g2.color = style.foreground
            val fm = g2.fontMetrics
            g2.drawString(text, (width - fm.stringWidth(text)) / 2, (height - fm.height) / 2 + fm.ascent)
        } finally {
            g2.dispose()
        }
    }
}
