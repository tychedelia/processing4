package processing.mode.python

import java.io.File
import java.io.IOException

data class PythonFrame(val file: String, val line: Int, val function: String?)

data class PythonError(val message: String, val frames: List<PythonFrame>) {
    fun locate(sources: List<File>): SourceLocation? {
        val canonical = sources.map { canonicalPath(it) }
        for (frame in frames.asReversed()) {
            val index = canonical.indexOf(canonicalPath(File(frame.file)))
            if (index != -1) return SourceLocation(index, frame.line - 1)
        }
        return null
    }

    private fun canonicalPath(file: File): String = try {
        file.canonicalPath
    } catch (_: IOException) {
        file.absolutePath
    }
}

data class SourceLocation(val codeIndex: Int, val line: Int)

class TracebackParser(private val onError: (PythonError) -> Unit) {
    private val frames = mutableListOf<PythonFrame>()
    private var inTraceback = false

    fun accept(line: String) {
        if (line.startsWith(HEADER)) {
            frames.clear()
            inTraceback = true
            return
        }
        if (!inTraceback) return
        FRAME.matchEntire(line)?.let {
            val (file, number, function) = it.destructured
            frames += PythonFrame(file, number.toInt(), function.ifEmpty { null })
            return
        }
        if (line.isEmpty() || line[0].isWhitespace()) return
        if (EXCEPTION.matches(line)) {
            inTraceback = false
            onError(PythonError(line.trim(), frames.toList()))
        }
    }

    private companion object {
        const val HEADER = "Traceback (most recent call last):"
        val FRAME = Regex("""^\s+File "(.+)", line (\d+)(?:, in (.*))?$""")
        val EXCEPTION = Regex("""^[A-Za-z_][\w.]*(?::.*)?$""")
    }
}
