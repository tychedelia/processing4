package processing.mode.python

import processing.app.Preferences
import processing.app.syntax.PdeInputHandler
import processing.app.ui.Editor
import java.awt.event.KeyEvent

class PythonInputHandler(editor: Editor) : PdeInputHandler(editor) {

    override fun handlePressed(event: KeyEvent): Boolean {
        if (event.isMetaDown) return false

        val code = event.keyCode
        val c = event.keyChar
        if (code == KeyEvent.VK_BACK_SPACE || code == KeyEvent.VK_DELETE || code == KeyEvent.VK_TAB ||
            code == KeyEvent.VK_ENTER || (c.code >= 32 && c.code != 127 && c != KeyEvent.CHAR_UNDEFINED)
        ) {
            editor.sketch.isModified = true
        }

        return when {
            code == KeyEvent.VK_TAB -> {
                handleTab(event)
                event.consume()
                true
            }
            code == KeyEvent.VK_ENTER -> {
                handleEnter()
                event.consume()
                true
            }
            else -> false
        }
    }

    private fun handleTab(event: KeyEvent) {
        val textarea = editor.textArea
        when {
            event.isShiftDown -> editor.handleOutdent()
            textarea.isSelectionActive -> editor.handleIndent()
            Preferences.getBoolean("editor.tabs.expand") ->
                textarea.selectedText = " ".repeat(Preferences.getInteger("editor.tabs.size"))
            else -> textarea.selectedText = "\t"
        }
    }

    private fun handleEnter() {
        val textarea = editor.textArea
        if (!Preferences.getBoolean("editor.indent")) {
            textarea.selectedText = "\n"
            return
        }
        val text = textarea.text
        val caret = textarea.selectionStart
        val lineStart = text.lastIndexOf('\n', caret - 1) + 1
        val before = text.substring(lineStart, caret)
        var indent = before.takeWhile { it == ' ' }.length
        if (before.trimEnd().endsWith(':')) {
            indent += Preferences.getInteger("editor.tabs.size")
        }
        var end = textarea.selectionStop
        while (end < text.length && text[end] == ' ') end++
        textarea.select(caret, end)
        textarea.selectedText = "\n" + " ".repeat(indent)
    }
}
