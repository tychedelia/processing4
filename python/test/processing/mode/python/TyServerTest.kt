package processing.mode.python

import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class TyServerTest {
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val interpreter: File? = System.getenv(PythonInterpreter.ENV_FALLBACK)
        ?.let { PythonInterpreter.executableIn(File(it), windows) }

    private fun problems(server: TyServer, file: File, text: String, tabIndex: Int, implicit: Boolean): List<PythonProblem> {
        val uri = file.toURI().toString()
        val prefix = if (implicit) PythonLanguageService.IMPLICIT_IMPORT else ""
        server.open(uri, prefix + text, 1)
        return server.diagnostics(uri).get(30, TimeUnit.SECONDS)
            .mapNotNull { PythonProblem.from(it, tabIndex, if (implicit) 1 else 0) }
    }

    @Test
    fun reportsSketchErrorsOnTheirOwnLines() {
        val python = interpreter
        assumeTrue(python != null, "set ${PythonInterpreter.ENV_FALLBACK} to check sketches")
        val ty = PythonInterpreter.languageServer(File("missing"), python, windows)
        assumeTrue(ty != null, "no ty next to $python")

        val folder = File(createTempDirectory("python-ty").toFile(), "foo").apply { mkdirs() }
        val main = File(folder, "foo.py")
        val helper = File(folder, "helper.py")
        val server = TyServer(ty!!, folder) { mapOf("environment" to mapOf("python" to python!!.absolutePath)) }
        try {
            val mainProblems = problems(
                server, main,
                "def setup():\n    size(200, 200)\n\ndef draw():\n    unused = 1\n    elipse(width, height, frame_count, PI)\n",
                0, implicit = true,
            )
            assertEquals(1, mainProblems.size, mainProblems.joinToString { it.message })
            val typo = mainProblems.single()
            assertEquals(0, typo.tabIndex)
            assertEquals(5, typo.lineNumber)
            assertEquals(4, typo.startOffset)
            assertEquals(10, typo.stopOffset)
            assertEquals(true, typo.isError)

            val helperProblems = problems(server, helper, "def grow():\n    size(10, 10)\n", 1, implicit = false)
            assertEquals(listOf(1 to 1), helperProblems.map { it.tabIndex to it.lineNumber })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun answersHoverSignatureAndCompletion() {
        val python = interpreter
        assumeTrue(python != null, "set ${PythonInterpreter.ENV_FALLBACK} to check sketches")
        val ty = PythonInterpreter.languageServer(File("missing"), python, windows)
        assumeTrue(ty != null, "no ty next to $python")

        val folder = File(createTempDirectory("python-ty").toFile(), "foo").apply { mkdirs() }
        val uri = File(folder, "foo.py").toURI().toString()
        val server = TyServer(ty!!, folder) { mapOf("environment" to mapOf("python" to python!!.absolutePath)) }
        try {
            server.open(uri, PythonLanguageService.IMPLICIT_IMPORT + "img = load_image('a.png')\nellipse(1, \n)\nimg.re\nelli\n", 1)
            val docs = server.hover(uri, Position(1, 8)).get(30, TimeUnit.SECONDS)
            assertContains(docs.orEmpty(), "Loads an image")
            val help = server.signature(uri, Position(2, 11)).get(30, TimeUnit.SECONDS)!!
            assertEquals(listOf("cx", "cy", "w", "h"), help.signatures[0].parameters.map { PythonSignature.parameter(it.label.left) })
            assertEquals(1, help.signatures[0].activeParameter)
            val members = server.completion(uri, Position(4, 6)).get(30, TimeUnit.SECONDS)
            assertContains(PythonCompletion.matching(members, "re").map { it.completionString }, "resize")
            val names = server.completion(uri, Position(5, 4)).get(30, TimeUnit.SECONDS)
            assertEquals(listOf("ellipse", "ellipse_mode"), PythonCompletion.matching(names, "elli").map { it.completionString }.filter { it.startsWith("ellipse") })
            assertEquals(emptyList(), names.map { it.label }.filter { "(import" in it })
        } finally {
            server.shutdown()
        }
    }
}
