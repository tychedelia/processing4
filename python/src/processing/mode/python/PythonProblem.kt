package processing.mode.python

import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import processing.app.Problem

class PythonProblem(
    private val tabIndex: Int,
    private val line: Int,
    private val start: Int,
    private val stop: Int,
    private val message: String,
    private val error: Boolean,
) : Problem {
    override fun isError(): Boolean = error
    override fun isWarning(): Boolean = !error
    override fun getTabIndex(): Int = tabIndex
    override fun getLineNumber(): Int = line
    override fun getMessage(): String = message
    override fun getStartOffset(): Int = start
    override fun getStopOffset(): Int = stop

    fun contains(tab: Int, line: Int, column: Int): Boolean =
        tab == tabIndex && line == this.line && column >= start && (stop == -1 || column <= stop)

    fun sameAs(other: PythonProblem): Boolean =
        tabIndex == other.tabIndex && line == other.line && message == other.message

    companion object {
        fun from(diagnostic: Diagnostic, tabIndex: Int, lineOffset: Int): PythonProblem? {
            val severity = diagnostic.severity ?: DiagnosticSeverity.Error
            if (severity != DiagnosticSeverity.Error && severity != DiagnosticSeverity.Warning) return null
            val range = diagnostic.range
            val line = range.start.line - lineOffset
            if (line < 0) return null
            val start = range.start.character
            val stop = if (range.end.line == range.start.line && range.end.character > start) range.end.character else -1
            return PythonProblem(tabIndex, line, start, stop, PythonSignature.problemMessage(diagnostic.message), severity == DiagnosticSeverity.Error)
        }
    }
}
