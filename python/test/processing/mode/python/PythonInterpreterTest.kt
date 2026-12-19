package processing.mode.python

import processing.utils.SketchException
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PythonInterpreterTest {
    private val root = createTempDirectory("python-interpreter").toFile()

    private fun touch(path: String): File =
        File(root, path).apply {
            parentFile.mkdirs()
            writeText("")
        }

    @Test
    fun preferenceExecutableWins() {
        val custom = touch("custom/bin/python3")
        touch("mode/runtime/bin/python3")
        val env = mapOf(PythonInterpreter.ENV_FALLBACK to touch("dev/python").path)

        val resolved = PythonInterpreter.resolve(custom.path, File(root, "mode"), env, windows = false)

        assertEquals(PythonInterpreter.Resolved(custom, PythonInterpreter.Source.PREFERENCE), resolved)
    }

    @Test
    fun preferenceVenvFolderResolvesExecutable() {
        val venvPython = touch("venv/bin/python3")

        val resolved = PythonInterpreter.resolve(File(root, "venv").path, File(root, "mode"), emptyMap(), windows = false)

        assertEquals(venvPython, resolved.executable)
    }

    @Test
    fun preferenceWindowsVenvUsesScripts() {
        val venvPython = touch("venv/Scripts/python.exe")

        val resolved = PythonInterpreter.resolve(File(root, "venv").path, File(root, "mode"), emptyMap(), windows = true)

        assertEquals(venvPython, resolved.executable)
    }

    @Test
    fun missingPreferenceFailsInsteadOfFallingBack() {
        touch("mode/runtime/bin/python3")

        assertFailsWith<SketchException> {
            PythonInterpreter.resolve(File(root, "missing").path, File(root, "mode"), emptyMap(), windows = false)
        }
    }

    @Test
    fun blankPreferenceIsIgnored() {
        val bundled = touch("mode/runtime/bin/python3")

        val resolved = PythonInterpreter.resolve("  ", File(root, "mode"), emptyMap(), windows = false)

        assertEquals(PythonInterpreter.Resolved(bundled, PythonInterpreter.Source.BUNDLED), resolved)
    }

    @Test
    fun bundledRuntimeBeforeEnvironment() {
        val bundled = touch("mode/runtime/bin/python3")
        val env = mapOf(PythonInterpreter.ENV_FALLBACK to touch("dev/python").path)

        val resolved = PythonInterpreter.resolve(null, File(root, "mode"), env, windows = false)

        assertEquals(PythonInterpreter.Resolved(bundled, PythonInterpreter.Source.BUNDLED), resolved)
    }

    @Test
    fun bundledWindowsRuntime() {
        val bundled = touch("mode/runtime/python.exe")

        val resolved = PythonInterpreter.resolve(null, File(root, "mode"), emptyMap(), windows = true)

        assertEquals(bundled, resolved.executable)
    }

    @Test
    fun environmentFallback() {
        val dev = touch("dev/.venv/bin/python")

        val resolved = PythonInterpreter.resolve(
            null,
            File(root, "mode"),
            mapOf(PythonInterpreter.ENV_FALLBACK to dev.path),
            windows = false,
        )

        assertEquals(PythonInterpreter.Resolved(dev, PythonInterpreter.Source.ENVIRONMENT), resolved)
    }

    @Test
    fun nothingFoundFails() {
        assertFailsWith<SketchException> {
            PythonInterpreter.resolve(null, File(root, "mode"), emptyMap(), windows = false)
        }
    }
}
