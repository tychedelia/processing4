package processing.mode.python

import processing.app.syntax.PdeTextAreaPainter
import processing.app.syntax.TextAreaDefaults
import processing.app.ui.Editor
import java.awt.EventQueue
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import javax.swing.ToolTipManager

class PythonTextAreaPainter(textArea: PythonTextArea, defaults: TextAreaDefaults) : PdeTextAreaPainter(textArea, defaults) {
    private data class Word(val tab: Int, val line: Int, val column: Int, val name: String)

    private var hovered: Word? = null
    private var hoverText: String? = null

    init {
        addMouseMotionListener(object : MouseMotionAdapter() {
            override fun mouseMoved(e: MouseEvent) = hover(e)
        })
    }

    override fun getToolTipText(event: MouseEvent): String? =
        super.getToolTipText(event) ?: hoverText?.takeIf { wordAt(event) == hovered }

    private fun hover(event: MouseEvent) {
        val word = wordAt(event)
        if (word == hovered) return
        hovered = word
        hoverText = null
        if (word == null) return
        val editor = editor as PythonEditor
        editor.language.hover(word.line, word.column).thenAccept { text ->
            EventQueue.invokeLater {
                if (word != hovered || text.isNullOrBlank()) return@invokeLater
                hoverText = editor.docsToolTip(PythonSignature.hoverHtml(text))
                ToolTipManager.sharedInstance().mouseMoved(event)
            }
        }
    }

    private fun wordAt(event: MouseEvent): Word? {
        if (event.x < Editor.LEFT_GUTTER) return null
        val line = event.y / getFontMetrics().height + textArea.firstLine
        if (line < 0 || line >= textArea.lineCount) return null
        val text = textArea.getLineText(line) ?: return null
        val end = text.length
        if (event.x > textArea.offsetToX(line, end)) return null
        val column = textArea.xToOffset(line, event.x).coerceIn(0, end)
        val start = column - text.take(column).takeLastWhile { it.isLetterOrDigit() || it == '_' }.length
        val name = text.drop(start).takeWhile { it.isLetterOrDigit() || it == '_' }
        if (name.isEmpty() || name.first().isDigit()) return null
        return Word((editor as PythonEditor).sketch.currentCodeIndex, line, start, name)
    }
}
