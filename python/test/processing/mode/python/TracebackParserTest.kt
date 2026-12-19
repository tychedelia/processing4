package processing.mode.python

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TracebackParserTest {
    private fun parse(text: String): List<PythonError> {
        val errors = mutableListOf<PythonError>()
        val parser = TracebackParser { errors += it }
        text.lines().forEach(parser::accept)
        return errors
    }

    @Test
    fun runtimeError() {
        val errors = parse(
            """
            hello from setup
            Traceback (most recent call last):
              File "<frozen runpy>", line 198, in _run_module_as_main
              File "/py/processing_py/__main__.py", line 82, in <module>
                main()
              File "/sketches/foo/foo.py", line 9, in draw
                x = 1 / 0
                    ~~^~~
            ZeroDivisionError: division by zero
            """.trimIndent()
        )

        assertEquals(1, errors.size)
        assertEquals("ZeroDivisionError: division by zero", errors[0].message)
        assertEquals(PythonFrame("/sketches/foo/foo.py", 9, "draw"), errors[0].frames.last())
        assertEquals(3, errors[0].frames.size)
    }

    @Test
    fun syntaxErrorFrameHasNoFunction() {
        val errors = parse(
            """
            Traceback (most recent call last):
              File "/py/processing_py/__main__.py", line 11, in run_sketch
                code = compile(f.read(), path, "exec")
              File "/sketches/foo/foo.py", line 3
                def setup(
                         ^
            SyntaxError: '(' was never closed
            """.trimIndent()
        )

        assertEquals("SyntaxError: '(' was never closed", errors.single().message)
        assertEquals(PythonFrame("/sketches/foo/foo.py", 3, null), errors.single().frames.last())
    }

    @Test
    fun chainedExceptionsReportEach() {
        val errors = parse(
            """
            Traceback (most recent call last):
              File "/sketches/foo/foo.py", line 2, in setup
            KeyError: 'a'

            During handling of the above exception, another exception occurred:

            Traceback (most recent call last):
              File "/sketches/foo/foo.py", line 4, in setup
            ValueError: bad
            """.trimIndent()
        )

        assertEquals(listOf("KeyError: 'a'", "ValueError: bad"), errors.map { it.message })
        assertEquals(4, errors.last().frames.single().line)
    }

    @Test
    fun ignoresOutputOutsideTracebacks() {
        assertEquals(emptyList(), parse("WARN bevy_render: something\nValueError: not a traceback"))
    }

    @Test
    fun exceptionWithoutMessage() {
        val errors = parse("Traceback (most recent call last):\n  File \"/a.py\", line 1, in <module>\nKeyboardInterrupt")

        assertEquals("KeyboardInterrupt", errors.single().message)
    }

    @Test
    fun locatesLastFrameInsideSketch() {
        val folder = createTempDirectory("python-sketch").toFile()
        val main = File(folder, "foo.py").apply { writeText("") }
        val helper = File(folder, "helper.py").apply { writeText("") }
        val error = PythonError(
            "NameError: name 'y' is not defined",
            listOf(
                PythonFrame(main.absolutePath, 5, "draw"),
                PythonFrame(File(folder, "./helper.py").path, 12, "step"),
                PythonFrame("/py/processing_py/__init__.py", 40, "wrapper"),
            ),
        )

        assertEquals(SourceLocation(1, 11), error.locate(listOf(main, helper)))
    }

    @Test
    fun locateReturnsNullOutsideSketch() {
        val error = PythonError("ImportError: x", listOf(PythonFrame("/py/site-packages/x.py", 1, "<module>")))

        assertNull(error.locate(listOf(File("/sketches/foo/foo.py"))))
    }
}
