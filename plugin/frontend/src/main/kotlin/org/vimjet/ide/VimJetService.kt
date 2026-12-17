package org.vimjet.ide

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.actionSystem.TypedAction
import com.intellij.openapi.editor.actionSystem.TypedActionHandler
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key as DataKey
import org.vimjet.engine.Key
import org.vimjet.engine.VimShared

/**
 * Application-wide state: the on/off switch, state shared by all editors and the per-editor sessions.
 *
 * Lifetimes: a [VimSession] belongs to its editor. It is disposed when the editor is released (also when its project
 * closes, which releases the project's editors) or when the emulation is switched off; as a child of this service it
 * is also disposed with the application or when the plugin is unloaded. The raw typed-key handler is put back then.
 */
@Service(Service.Level.APP)
class VimJetService : Disposable {
    /** Options, registers, search and repeat history shared by all editors. */
    val shared = VimShared().also {
        // The IDE user expects typed new lines to keep their indent; Vim's built-in default is off.
        it.options.set("autoindent")
    }
    private var attachLogged = false
    private var originalTypedHandler: TypedActionHandler? = null
    private var ourTypedHandler: TypedActionHandler? = null

    var enabled: Boolean = PropertiesComponent.getInstance().getBoolean(ENABLED_PROPERTY, true)
        set(value) {
            if (field == value) return
            field = value
            PropertiesComponent.getInstance().setValue(ENABLED_PROPERTY, value, true)
            for (editor in EditorFactory.getInstance().allEditors) if (value) attach(editor) else detach(editor)
            for (p in com.intellij.openapi.project.ProjectManager.getInstance().openProjects) VimModeWidget.refresh(p)
        }

    fun session(editor: Editor): VimSession? = editor.getUserData(SESSION)

    /**
     * Only real file editors get Vim keys: no dialogs' text fields, consoles, terminals, diff or preview editors, and
     * no viewers. (A file too large for a normal editor is shown by the IDE in a read-only viewer of its own: it is
     * left alone as well.)
     */
    private fun eligible(editor: Editor): Boolean =
        // The light test fixture creates its file editors as UNTYPED; in production only MAIN_EDITOR qualifies.
        (editor.editorKind == EditorKind.MAIN_EDITOR ||
            (editor.editorKind == EditorKind.UNTYPED && ApplicationManager.getApplication().isUnitTestMode)) && !editor.isOneLineMode && !editor.isViewer && editor.project != null && !editor.isDisposed

    fun attach(editor: Editor) {
        if (!enabled || !eligible(editor) || editor.getUserData(SESSION) != null) return
        installTypedHandler()
        val session = VimSession(editor, shared)
        Disposer.register(this, session)
        editor.putUserData(SESSION, session)
        if (!attachLogged) {
            attachLogged = true
            LOG.info("VimJet: attached to the first editor (kind ${editor.editorKind}, ${editor.document.lineCount} lines); time budget per key ${VimSession.TIME_BUDGET_MS} ms")
            runSelfTest(editor, session)
        }
    }

    /**
     * Smoke check for a real IDE that nobody can type into, e.g. the split-mode sandbox started from Gradle:
     * with -Dvimjet.selfTestKeys=... (or the environment variable VIMJET_SELFTEST_KEYS, which also reaches the
     * frontend process of Remote Development) the keys are typed into the first editor a few seconds after it
     * opens, and the result is written to the log. Does nothing unless one of the two is set.
     */
    private fun runSelfTest(editor: Editor, session: VimSession) {
        val keys = System.getProperty("vimjet.selfTestKeys") ?: System.getenv("VIMJET_SELFTEST_KEYS") ?: return
        val timer = javax.swing.Timer(4000) {
            // Go through invokeLater: like a real key event, that is a write-safe context (a bare timer callback is not).
            ApplicationManager.getApplication().invokeLater {
                if (editor.isDisposed) return@invokeLater
                try {
                    session.handleKeys(org.vimjet.engine.Keys.parse(keys))
                    LOG.info("VimJet self-test: typed '$keys'; mode ${session.engine.mode}; text is now: " +
                        editor.document.text.take(300).replace("\n", "\\n"))
                    val later = javax.swing.Timer(3000) { LOG.info("VimJet self-test: 3 s later the editor is ${if (editor.isDisposed) "closed" else "open"}") }
                    later.isRepeats = false
                    later.start()
                } catch (e: Exception) {
                    LOG.warn("VimJet self-test failed for '$keys'", e)
                }
            }
        }
        timer.isRepeats = false
        timer.start()
    }

    fun detach(editor: Editor) {
        val session = editor.getUserData(SESSION) ?: return
        editor.putUserData(SESSION, null)
        Disposer.dispose(session)
    }

    private fun installTypedHandler() {
        if (ourTypedHandler != null) return
        val typedAction = TypedAction.getInstance()
        val original = typedAction.rawHandler
        val ours = object : TypedActionHandler {
            override fun execute(editor: Editor, charTyped: Char, dataContext: DataContext) {
                val session = if (enabled) editor.getUserData(SESSION) else null
                if (session == null || session.passTypedToIde()) original.execute(editor, charTyped, dataContext)
                else session.handleKey(Key(charTyped.code))
            }
        }
        originalTypedHandler = original
        ourTypedHandler = ours
        typedAction.setupRawHandler(ours)
    }

    override fun dispose() {
        // sessions are children of this service and are disposed by the Disposer; drop their editor keys
        ApplicationManager.getApplication()?.getServiceIfCreated(EditorFactory::class.java)?.let { f ->
            for (editor in f.allEditors) editor.putUserData(SESSION, null)
        }
        val ours = ourTypedHandler ?: return
        val typedAction = TypedAction.getInstance()
        // put the previous handler back unless somebody else has wrapped ours in the meantime
        if (typedAction.rawHandler === ours) originalTypedHandler?.let { typedAction.setupRawHandler(it) }
        ourTypedHandler = null
        originalTypedHandler = null
    }

    companion object {
        private val LOG = com.intellij.openapi.diagnostic.Logger.getInstance(VimJetService::class.java)
        private const val ENABLED_PROPERTY = "org.vimjet.enabled"
        private val SESSION = DataKey.create<VimSession>("org.vimjet.session")

        fun getInstance(): VimJetService = ApplicationManager.getApplication().getService(VimJetService::class.java)
    }
}

/** Creates and disposes the per-editor sessions. */
class VimEditorListener : EditorFactoryListener {
    override fun editorCreated(event: EditorFactoryEvent) = VimJetService.getInstance().attach(event.editor)
    override fun editorReleased(event: EditorFactoryEvent) = VimJetService.getInstance().detach(event.editor)
}

/** Tools | VimJet: switches the emulation on and off for all editors. */
class VimJetToggleAction : ToggleAction(), DumbAware {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    override fun isSelected(e: AnActionEvent): Boolean = VimJetService.getInstance().enabled
    override fun setSelected(e: AnActionEvent, state: Boolean) { VimJetService.getInstance().enabled = state }
}
