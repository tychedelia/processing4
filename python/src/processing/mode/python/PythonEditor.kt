package processing.mode.python

import processing.app.Base
import processing.app.Formatter
import processing.app.Language
import processing.app.Mode
import processing.app.Platform
import processing.app.Preferences
import processing.app.syntax.JEditTextArea
import processing.app.syntax.PdeTextAreaDefaults
import processing.app.ui.About
import processing.app.ui.Editor
import processing.app.ui.EditorState
import processing.app.ui.EditorStatus
import processing.app.ui.EditorButton
import processing.app.ui.EditorFooter
import processing.app.ui.EditorToolbar
import processing.app.ui.Theme
import processing.app.ui.Toolkit
import processing.app.ui.showWelcomeScreen
import java.awt.EventQueue
import java.io.File
import java.io.IOException
import java.awt.event.ActionEvent
import javax.swing.Box
import javax.swing.JLabel
import javax.swing.JMenu
import javax.swing.JMenuItem
import javax.swing.Timer

class PythonEditor(base: Base, path: String?, state: EditorState?, mode: Mode) :
    Editor(base, path, state, mode) {

    private val pythonMode = mode as PythonMode

    @Volatile
    private var runner: PythonRunner? = null

    private var runnerHot = false

    private var liveText: String? = null

    private var liveChanged = 0L

    private val liveTimer = Timer(LIVE_POLL_MS) { liveTick() }

    internal val language = PythonLanguageService(this, pythonMode)

    private var argumentHint: String? = null

    private var hintRequest = 0

    init {
        language.start()
        textarea.addCaretListener {
            language.caretMoved()
            fetchArgumentHint()
        }
    }

    private fun fetchArgumentHint() {
        val request = ++hintRequest
        val caret = textarea.caretPosition
        val name = if (textarea.isSelectionActive) null else PythonSignature.callName(textarea.text, caret)
        if (name == null) {
            showArgumentHint(null)
            return
        }
        val line = textarea.caretLine
        language.signature(line, caret - textarea.getLineStartOffset(line)).thenAccept { help ->
            EventQueue.invokeLater {
                if (request != hintRequest) return@invokeLater
                val signature = help?.signatures?.getOrNull(help.activeSignature ?: 0)
                val parameters = signature?.parameters.orEmpty().mapNotNull { it.label.left }
                val active = signature?.activeParameter ?: help?.activeParameter
                showArgumentHint(if (signature == null) null else PythonSignature.hint(name, parameters, active))
            }
        }
    }

    private fun showArgumentHint(hint: String?) {
        val previous = argumentHint
        argumentHint = hint
        if (hint != null) {
            statusMessage(hint, EditorStatus.NOTICE)
        } else if (previous != null) {
            if (statusMode == EditorStatus.NOTICE) statusEmpty()
            updateEditorStatus()
        }
    }

    override fun updateEditorStatus() {
        val hint = argumentHint
        if (hint != null && statusMode != EditorStatus.ERROR) {
            statusMessage(hint, EditorStatus.NOTICE)
        } else {
            super.updateEditorStatus()
        }
    }

    fun docsToolTip(html: String): String =
        toolTipContent(html, Theme.get("errors.selection.bgcolor"))

    override fun createFooter(): EditorFooter {
        val footer = super.createFooter()
        addErrorTable(footer)
        return footer
    }

    override fun dispose() {
        language.dispose()
        super.dispose()
    }

    override fun createTextArea(): JEditTextArea =
        PythonTextArea(PdeTextAreaDefaults(), this)

    override fun createToolbar(): EditorToolbar = PythonToolbar(this)

    override fun createFormatter(): Formatter = Formatter { it }

    override fun buildFileMenu(): JMenu = buildFileMenu(arrayOf())

    override fun buildSketchMenu(): JMenu {
        val runItem = Toolkit.newJMenuItem(Language.text("menu.sketch.run"), 'R'.code)
        runItem.addActionListener { handleRun() }

        val stopItem = JMenuItem(Language.text("menu.sketch.stop"))
        stopItem.addActionListener { handleStop() }

        return buildSketchMenu(arrayOf(runItem, stopItem))
    }

    override fun buildHelpMenu(): JMenu {
        val menu = JMenu(Language.text("menu.help"))
        if (!Platform.isMacOS()) {
            val about = JMenuItem(Language.text("menu.help.about"))
            about.addActionListener { About(this) }
            menu.add(about)
        }
        val welcome = JMenuItem(Language.text("menu.help.welcome"))
        welcome.addActionListener { showWelcomeScreen(base) }
        menu.add(welcome)
        return menu
    }

    override fun handleImportLibrary(name: String?) {
        statusNotice("Libraries are not supported in Python mode yet.")
    }

    override fun getCommentPrefix(): String = "# "

    override fun internalCloseRunner() {
        handleStop()
    }

    override fun deactivateRun() {
        toolbar.deactivateRun()
    }

    fun handleRun() {
        if (runner?.isAlive() == true && runnerHot) {
            reload()
            return
        }
        if (runner != null) {
            handleStop()
        }
        prepareRun()
        try {
            if (sketch.isModified && !sketch.save()) {
                statusNotice(Language.text("editor.status.saving.canceled"))
                return
            }
        } catch (e: IOException) {
            statusError(e)
            return
        }

        val interpreter = try {
            pythonMode.resolveInterpreter()
        } catch (e: Exception) {
            statusError(e)
            return
        }

        val sketchFolder = sketch.folder
        val mainFile = File(sketch.mainPath)
        val hot = Preferences.getBoolean(HOT_RELOAD_PREF)
        val builder = PythonLaunch.processBuilder(interpreter.executable, sketchFolder, mainFile, pythonMode.modulePath(), hot)
        val console = console
        var reported = false
        lateinit var launched: PythonRunner
        launched = PythonRunner(
            builder,
            out = { console.out.print(it) },
            err = { console.err.print(it) },
            onError = { error ->
                EventQueue.invokeLater {
                    if (runner === launched) {
                        reported = true
                        showError(error)
                    }
                }
            },
            onExit = { code -> EventQueue.invokeLater { if (runner === launched) runnerExited(code, reported) } },
        )
        runner = launched
        runnerHot = hot
        toolbar.activateRun()
        try {
            launched.start()
            if (hot) startLive()
        } catch (e: IOException) {
            runner = null
            deactivateRun()
            statusError("Could not start ${interpreter.executable}: ${e.message}")
        }
    }

    private fun reload() {
        try {
            if (sketch.isModified && !sketch.save()) {
                statusNotice(Language.text("editor.status.saving.canceled"))
                return
            }
            statusNotice("Reloaded.")
        } catch (e: IOException) {
            statusError(e)
        }
    }

    private fun startLive() {
        liveText = null
        liveTimer.start()
    }

    private fun liveTick() {
        if (runner == null || !runnerHot) {
            liveTimer.stop()
            return
        }
        if (!Preferences.getBoolean(HOT_RELOAD_PREF) || !Preferences.getBoolean(LIVE_RELOAD_PREF) || sketch.isReadOnly) return
        val text = textarea.text
        val now = System.currentTimeMillis()
        if (text != liveText) {
            liveText = text
            liveChanged = now
            return
        }
        if (sketch.isModified && now - liveChanged >= LIVE_SETTLE_MS) {
            try {
                sketch.save()
            } catch (e: IOException) {
                statusError(e)
            }
        }
    }

    fun handleStop() {
        liveTimer.stop()
        val current = runner ?: return
        runner = null
        toolbar.activateStop()
        current.stop()
        toolbar.deactivateStop()
        deactivateRun()
        toFront()
    }

    private fun runnerExited(code: Int, reported: Boolean) {
        liveTimer.stop()
        runner = null
        deactivateRun()
        if (code != 0 && !reported) {
            statusError("Sketch exited with code $code")
        }
    }

    private fun showError(error: PythonError) {
        val location = error.locate(sketch.code.map { it.file })
        if (location != null && location.codeIndex < sketch.codeCount) {
            sketch.setCurrentCode(location.codeIndex)
            val line = location.line
            if (line >= 0 && line < textarea.lineCount) {
                val start = textarea.getLineStartOffset(line)
                val stop = textarea.getLineStopOffset(line) - 1
                highlight(location.codeIndex, start, stop)
            }
        }
        statusError(error.message)
    }

    private class PythonToolbar(private val editor: PythonEditor) : EditorToolbar(editor) {
        private lateinit var hotButton: EditorButton
        private lateinit var liveButton: EditorButton

        override fun handleRun(modifiers: Int) {
            editor.handleRun()
        }

        override fun handleStop() {
            editor.handleStop()
        }

        override fun addModeButtons(box: Box, label: JLabel) {
            hotButton = object : EditorButton(this, "theme/toolbar/hot-reload", "Hot Reload") {
                override fun actionPerformed(e: ActionEvent) {
                    Preferences.setBoolean(HOT_RELOAD_PREF, !Preferences.getBoolean(HOT_RELOAD_PREF))
                    updateReloadButtons()
                }
            }
            liveButton = object : EditorButton(this, "theme/toolbar/live-reload", "Live Reload") {
                override fun actionPerformed(e: ActionEvent) {
                    if (!isEnabled) return
                    Preferences.setBoolean(LIVE_RELOAD_PREF, !Preferences.getBoolean(LIVE_RELOAD_PREF))
                    updateReloadButtons()
                }
            }
            updateReloadButtons()
            box.add(hotButton)
            addGap(box)
            box.add(liveButton)
            addGap(box)
        }

        private fun updateReloadButtons() {
            val hot = Preferences.getBoolean(HOT_RELOAD_PREF)
            hotButton.setSelected(hot)
            liveButton.isEnabled = hot
            liveButton.setSelected(hot && Preferences.getBoolean(LIVE_RELOAD_PREF))
            repaint()
        }
    }

    companion object {
        const val HOT_RELOAD_PREF = "python.hot_reload"
        const val LIVE_RELOAD_PREF = "python.live_reload"
        private const val LIVE_POLL_MS = 200
        private const val LIVE_SETTLE_MS = 600L
    }
}
