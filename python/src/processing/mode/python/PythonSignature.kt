package processing.mode.python

object PythonSignature {
    fun hint(name: String, parameters: List<String>, active: Int?): String? {
        val shown = parameters.filter { it != "*" && it != "/" }.map { parameter(it) }
        if (shown.all { it.startsWith("*") }) return null
        val current = active?.let { parameters.getOrNull(it) }?.let { parameter(it) }
        val signature = "$name(${shown.joinToString(", ")})"
        return if (current == null) signature else "$signature  \u2192  $current"
    }

    fun parameter(label: String): String {
        val text = label.trim()
        val equals = topLevel(text, '=').lastOrNull()
        val name = text.substring(0, topLevel(text, ':').firstOrNull() ?: equals ?: text.length).trim()
        return if (equals == null) name else "$name=${text.substring(equals + 1).trim()}"
    }

    fun completionLabel(name: String, detail: String?, callable: Boolean): String {
        if (!callable) return if (detail.isNullOrBlank()) name else "$name : ${simplifyTypes(detail)}"
        val open = detail?.indexOf('(') ?: -1
        if (open == -1) return "$name()"
        val close = topLevel(detail!!.substring(open + 1), ')').firstOrNull() ?: return "$name()"
        val parameters = splitParameters(detail.substring(open + 1, open + 1 + close))
            .filter { it != "*" && it != "/" }
            .map { parameter(it) }
        if (parameters.isNotEmpty() && parameters.all { it.startsWith("*") }) return "$name(...)"
        return "$name(${parameters.joinToString(", ")})"
    }

    fun hoverHtml(text: String): String {
        val parts = text.split(Regex("\\n-{3,}\\n"), limit = 2)
        val signature = simplifyTypes(parts[0].trim())
        val oneLine = signature.replace(Regex("\\(\\s+"), "(").replace(Regex(",\\s+"), ", ").replace(Regex("\\s+\\)"), ")")
        val code = if (oneLine.length <= MAX_LINE) oneLine else signature
        val docs = parts.getOrNull(1)?.trim()?.substringBefore("\n\n")?.replace(Regex("\\s+"), " ").orEmpty()
        val shown = wrap(code).joinToString("<br>") { "<b>" + escape(it).replace(" ", "&nbsp;") + "</b>" }
        return if (docs.isEmpty()) shown else shown + "<br>" + wrap(docs).joinToString("<br>") { escape(it) }
    }

    fun callName(text: String, caret: Int): String? {
        val open = ArrayDeque<Int>()
        var i = 0
        while (i < caret) {
            val c = text[i]
            when (c) {
                '#' -> {
                    i = text.indexOf('\n', i)
                    if (i == -1 || i >= caret) return null
                }
                '"', '\'' -> {
                    i = stringEnd(text, i)
                    if (i > caret) break
                    continue
                }
                '(', '[', '{' -> open.addLast(i)
                ')', ']', '}' -> open.removeLastOrNull()
            }
            i++
        }
        for (position in open.asReversed()) {
            if (text[position] != '(') continue
            val before = text.substring(0, position)
            val name = before.takeLastWhile { it.isLetterOrDigit() || it == '_' }
            if (name.isEmpty() || name in KEYWORDS) continue
            val line = before.dropLast(name.length).substringAfterLast('\n').trim()
            return if (line == "def" || line == "class" || line == "async def") null else name
        }
        return null
    }

    fun problemMessage(message: String): String =
        simplifyTypes(message.lineSequence().first().trim()).replace(Regex("`Literal\\[(.*?)]`"), "`$1`")

    fun simplifyTypes(text: String): String =
        text.replace("SupportsFloat | SupportsIndex", "float")
            .replace("SupportsFloat", "float")
            .replace("SupportsIndex", "int")

    private fun stringEnd(text: String, start: Int): Int {
        val quote = text[start]
        val triple = text.startsWith("$quote$quote$quote", start)
        var i = start + if (triple) 3 else 1
        while (i < text.length) {
            when {
                text[i] == '\\' -> i++
                triple && text.startsWith("$quote$quote$quote", i) -> return i + 3
                !triple && text[i] == quote -> return i + 1
                !triple && text[i] == '\n' -> return i
            }
            i++
        }
        return text.length + 1
    }

    private fun splitParameters(text: String): List<String> {
        val commas = topLevel(text, ',')
        val starts = listOf(0) + commas.map { it + 1 }
        val ends = commas + text.length
        return starts.zip(ends) { start, end -> text.substring(start, end).trim() }.filter { it.isNotEmpty() }
    }

    private fun topLevel(text: String, target: Char): List<Int> {
        val found = mutableListOf<Int>()
        var depth = 0
        var quote: Char? = null
        for ((i, c) in text.withIndex()) {
            if (quote != null) {
                if (c == quote) quote = null
                continue
            }
            if (depth == 0 && c == target) found += i
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                '"', '\'' -> quote = c
            }
        }
        return found
    }

    private fun wrap(text: String): List<String> = text.split('\n').flatMap { line ->
        val lines = mutableListOf<String>()
        var rest = line
        while (rest.length > MAX_LINE) {
            val space = rest.lastIndexOf(' ', MAX_LINE)
            if (space <= rest.indexOfFirst { it != ' ' }) break
            lines += rest.substring(0, space)
            rest = rest.substring(space + 1)
        }
        lines + rest
    }

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val MAX_LINE = 80
    private val KEYWORDS = setOf(
        "and", "assert", "await", "del", "elif", "else", "except", "for", "from", "if", "in", "is",
        "lambda", "not", "or", "raise", "return", "while", "with", "yield",
    )
}
