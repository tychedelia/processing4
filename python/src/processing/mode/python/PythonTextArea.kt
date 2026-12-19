package processing.mode.python

import processing.app.Preferences
import processing.app.syntax.CompletionTextArea
import processing.app.syntax.TextAreaDefaults
import processing.app.syntax.TextAreaPainter
import java.awt.EventQueue
import javax.swing.DefaultListModel

class PythonTextArea(defaults: TextAreaDefaults, editor: PythonEditor) :
    CompletionTextArea(defaults, PythonInputHandler(editor), editor) {

    private var request = 0

    override fun createPainter(defaults: TextAreaDefaults): TextAreaPainter = PythonTextAreaPainter(this, defaults)

    override fun isCompletionEnabled(): Boolean = Preferences.getBoolean("pdex.completion")

    override fun isCompletionTriggerEnabled(): Boolean = Preferences.getBoolean("pdex.completion.trigger")

    override fun hideSuggestion() {
        request++
        super.hideSuggestion()
    }

    override fun fetchPhrase() {
        val caret = caretPosition
        val line = caretLine
        val column = caret - getLineStartOffset(line)
        val word = completionWord(getLineText(line).orEmpty().take(column))
        if (word == null) {
            hideSuggestion()
            return
        }
        val current = ++request
        (editor as PythonEditor).language.completion(line, column).thenAccept { items ->
            EventQueue.invokeLater {
                if (current != request) return@invokeLater
                if (caret != caretPosition) {
                    if (caretLine == line && caretPosition > caret) fetchPhrase() else hideSuggestion()
                    return@invokeLater
                }
                val model = DefaultListModel<PythonCompletion>()
                PythonCompletion.matching(items.orEmpty(), word).forEach { model.addElement(it) }
                if (model.isEmpty) hideSuggestion() else showSuggestion(model, word)
            }
        }
    }

    companion object {
        fun completionWord(before: String): String? {
            val word = before.takeLastWhile { it.isLetterOrDigit() || it == '_' }
            if (word.firstOrNull()?.isDigit() == true) return null
            val rest = before.dropLast(word.length)
            if (!rest.endsWith('.')) return word.ifEmpty { null }
            val owner = rest.dropLast(1).takeLastWhile { it.isLetterOrDigit() || it == '_' }
            return if (owner.firstOrNull()?.isDigit() == true) null else word
        }
    }
}
