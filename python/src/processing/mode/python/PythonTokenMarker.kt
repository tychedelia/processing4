package processing.mode.python

import processing.app.syntax.PdeTokenMarker
import processing.app.syntax.Token
import processing.app.ui.Editor
import javax.swing.text.Segment

class PythonTokenMarker : PdeTokenMarker() {
    private class Marks(var lastOffset: Int, var lastKeyword: Int)

    override fun markTokensImpl(initial: Byte, line: Segment, lineIndex: Int): Byte {
        val array = line.array
        val end = line.offset + line.count
        var token = initial
        val marks = Marks(line.offset, line.offset)

        var i = line.offset
        while (i < end) {
            val c = array[i]
            when (token) {
                Token.NULL -> when {
                    c == '#' -> {
                        keyword(marks, line, i)
                        addToken(i - marks.lastOffset, Token.NULL)
                        addToken(end - i, Token.COMMENT1)
                        marks.lastOffset = end
                        marks.lastKeyword = end
                        i = end
                        continue
                    }
                    c == '"' || c == '\'' -> {
                        keyword(marks, line, i)
                        addToken(i - marks.lastOffset, Token.NULL)
                        val triple = i + 2 < end && array[i + 1] == c && array[i + 2] == c
                        token = when {
                            triple && c == '"' -> TRIPLE_DOUBLE
                            triple -> TRIPLE_SINGLE
                            c == '"' -> Token.LITERAL1
                            else -> Token.LITERAL2
                        }
                        marks.lastOffset = i
                        marks.lastKeyword = i
                        i += if (triple) 3 else 1
                        continue
                    }
                    !c.isLetterOrDigit() && c != '_' -> keyword(marks, line, i)
                }

                Token.LITERAL1, Token.LITERAL2 -> {
                    val quote = if (token == Token.LITERAL1) '"' else '\''
                    if (c == '\\') {
                        i += 2
                        continue
                    }
                    if (c == quote) {
                        addToken(i + 1 - marks.lastOffset, Token.LITERAL1)
                        token = Token.NULL
                        marks.lastOffset = i + 1
                        marks.lastKeyword = i + 1
                    }
                }

                TRIPLE_DOUBLE, TRIPLE_SINGLE -> {
                    val quote = if (token == TRIPLE_DOUBLE) '"' else '\''
                    if (c == '\\') {
                        i += 2
                        continue
                    }
                    if (c == quote && i + 2 < end && array[i + 1] == quote && array[i + 2] == quote) {
                        addToken(i + 3 - marks.lastOffset, Token.LITERAL1)
                        token = Token.NULL
                        marks.lastOffset = i + 3
                        marks.lastKeyword = i + 3
                        i += 3
                        continue
                    }
                }
            }
            i++
        }

        if (token == Token.NULL) {
            keyword(marks, line, end)
        }
        when (token) {
            Token.LITERAL1, Token.LITERAL2 -> {
                addToken(end - marks.lastOffset, Token.INVALID)
                token = Token.NULL
            }
            TRIPLE_DOUBLE, TRIPLE_SINGLE -> addToken(end - marks.lastOffset, Token.LITERAL1)
            else -> addToken(end - marks.lastOffset, token)
        }
        return token
    }

    private fun keyword(marks: Marks, line: Segment, i: Int) {
        val length = i - marks.lastKeyword
        val map = keywordColoring
        if (map != null && length > 0) {
            val paren = Editor.checkParen(line.array, i, line.array.size)
            val id = map.lookup(line, marks.lastKeyword, length, paren)
            if (id != Token.NULL) {
                if (marks.lastKeyword != marks.lastOffset) {
                    addToken(marks.lastKeyword - marks.lastOffset, Token.NULL)
                }
                addToken(length, id)
                marks.lastOffset = i
            }
        }
        marks.lastKeyword = i + 1
    }

    private companion object {
        const val TRIPLE_DOUBLE: Byte = Token.INTERNAL_FIRST
        const val TRIPLE_SINGLE: Byte = (Token.INTERNAL_FIRST + 1).toByte()
    }
}
