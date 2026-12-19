package processing.mode.python

import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemKind
import processing.app.syntax.CompletionPanel

class PythonCompletion(private val name: String, private val label: String, private val kind: CompletionPanel.Kind) :
    CompletionPanel.Item {

    override fun getLabel(): String = label
    override fun getCompletionString(): String = name
    override fun getKind(): CompletionPanel.Kind = kind
    override fun toString(): String = label

    companion object {
        fun matching(items: List<CompletionItem>, word: String): List<PythonCompletion> = items
            .filter { it.label.startsWith(word, ignoreCase = true) && it.label != word }
            .filter { it.label.all { c -> c.isLetterOrDigit() || c == '_' } && it.additionalTextEdits.isNullOrEmpty() }
            .filter { word.startsWith("_") || !it.label.startsWith("_") }
            .sortedWith(compareBy({ !it.label.startsWith(word) }, { it.sortText ?: it.label }))
            .map { from(it) }

        private fun from(item: CompletionItem): PythonCompletion {
            val kind = when (item.kind) {
                CompletionItemKind.Function, CompletionItemKind.Method, CompletionItemKind.Constructor -> CompletionPanel.Kind.METHOD
                CompletionItemKind.Class, CompletionItemKind.Module, CompletionItemKind.Interface -> CompletionPanel.Kind.CLASS
                CompletionItemKind.Variable -> CompletionPanel.Kind.LOCAL
                else -> CompletionPanel.Kind.FIELD
            }
            val label = if (kind == CompletionPanel.Kind.CLASS) {
                item.label
            } else {
                PythonSignature.completionLabel(item.label, item.detail, kind == CompletionPanel.Kind.METHOD)
            }
            return PythonCompletion(item.label, label, kind)
        }
    }
}
