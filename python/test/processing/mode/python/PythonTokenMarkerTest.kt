package processing.mode.python

import processing.app.syntax.Token
import javax.swing.text.Segment
import kotlin.test.Test
import kotlin.test.assertEquals

class PythonTokenMarkerTest {
    private val marker = PythonTokenMarker().apply {
        addColoring("def", "KEYWORD1")
        addColoring("if", "KEYWORD3")
        addColoring("ellipse", "FUNCTION1")
    }

    private fun tokens(vararg lines: String): List<List<Pair<String, Byte>>> {
        val state = marker.createStateInstance()
        state.insertLines(0, lines.size)
        return lines.mapIndexed { index, line ->
            val chars = line.toCharArray()
            var token: Token? = state.markTokens(Segment(chars, 0, chars.size), index)
            var offset = 0
            val out = mutableListOf<Pair<String, Byte>>()
            while (token != null && token.id != Token.END) {
                if (token.length > 0) out += line.substring(offset, offset + token.length) to token.id
                offset += token.length
                token = token.next
            }
            out
        }
    }

    @Test
    fun hashStartsComment() {
        assertEquals(
            listOf("x = 1 " to Token.NULL, "# if ellipse()" to Token.COMMENT1),
            tokens("x = 1 # if ellipse()").single(),
        )
    }

    @Test
    fun floorDivisionIsNotComment() {
        assertEquals(listOf("a // b" to Token.NULL), tokens("a // b").single())
    }

    @Test
    fun keywordsAndFunctions() {
        assertEquals(
            listOf("def" to Token.KEYWORD1, " draw():" to Token.NULL),
            tokens("def draw():").single(),
        )
        assertEquals(
            listOf("    " to Token.NULL, "ellipse" to Token.FUNCTION1, "(1, 2)" to Token.NULL),
            tokens("    ellipse(1, 2)").single(),
        )
    }

    @Test
    fun stringsHideHashAndKeywords() {
        assertEquals(
            listOf("s = " to Token.NULL, "'# if'" to Token.LITERAL1, " " to Token.NULL, "\"it's\"" to Token.LITERAL1),
            tokens("s = '# if' \"it's\"").single(),
        )
    }

    @Test
    fun tripleQuotedStringsSpanLines() {
        val result = tokens("\"\"\"doc", "# not a comment", "end\"\"\" if")

        assertEquals(listOf("\"\"\"doc" to Token.LITERAL1), result[0])
        assertEquals(listOf("# not a comment" to Token.LITERAL1), result[1])
        assertEquals(listOf("end\"\"\"" to Token.LITERAL1, " " to Token.NULL, "if" to Token.KEYWORD3), result[2])
    }
}
