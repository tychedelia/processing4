package processing.mode.python

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PythonLaunchTest {
    private val sketch = File("/sketches/foo")

    private fun inherited() = mutableMapOf(
        "PATH" to "/usr/bin",
        "HOME" to "/Users/someone",
        "PYTHONHOME" to "/opt/python",
        "PYTHONPATH" to "/elsewhere",
        "VIRTUAL_ENV" to "/venv",
        "PYTHONSTARTUP" to "/startup.py",
        "PYTHONUSERBASE" to "/userbase",
        "__PYVENV_LAUNCHER__" to "/launcher",
        "CONDA_PREFIX" to "/conda",
        "CONDA_DEFAULT_ENV" to "base",
        "conda_shlvl" to "1",
    )

    @Test
    fun scrubsInheritedPythonEnvironment() {
        val env = inherited()

        PythonLaunch.configureEnvironment(env, sketch, null)

        for (name in listOf("PYTHONHOME", "PYTHONPATH", "VIRTUAL_ENV", "PYTHONSTARTUP", "PYTHONUSERBASE",
            "__PYVENV_LAUNCHER__", "CONDA_PREFIX", "CONDA_DEFAULT_ENV", "conda_shlvl")) {
            assertFalse(name in env, "$name should be removed")
        }
        assertEquals("/usr/bin", env["PATH"])
        assertEquals("/Users/someone", env["HOME"])
    }

    @Test
    fun setsSketchEnvironment() {
        val env = inherited()

        PythonLaunch.configureEnvironment(env, sketch, null)

        assertEquals(File(sketch, "data").absolutePath, env["PROCESSING_ASSET_ROOT"])
        assertEquals("1", env["PYTHONUNBUFFERED"])
        assertEquals("1", env["PYTHONDONTWRITEBYTECODE"])
        assertEquals("1", env["PYTHONUTF8"])
        assertEquals("1", env["PYTHONNOUSERSITE"])
        assertEquals("1", env["NO_COLOR"])
    }

    @Test
    fun modulePathBecomesPythonPath() {
        val env = inherited()

        PythonLaunch.configureEnvironment(env, sketch, " /Users/someone/modules ")

        assertEquals("/Users/someone/modules", env["PYTHONPATH"])
    }

    @Test
    fun blankModulePathLeavesPythonPathUnset() {
        val env = inherited()

        PythonLaunch.configureEnvironment(env, sketch, "")

        assertFalse("PYTHONPATH" in env)
    }

    @Test
    fun processBuilderRunsLauncherInSketchFolder() {
        val python = File("/runtime/bin/python3")
        val main = File(sketch, "foo.py")

        val builder = PythonLaunch.processBuilder(python, sketch, main, null)

        assertEquals(listOf(python.absolutePath, "-m", "processing_py", "run", "--implicit-import", main.absolutePath), builder.command())
        assertEquals(sketch, builder.directory())
        assertTrue(builder.environment().keys.none { PythonLaunch.isScrubbed(it) })
    }

    @Test
    fun hotReloadAddsFlagBeforeSketch() {
        val python = File("/runtime/bin/python3")
        val main = File(sketch, "foo.py")

        val builder = PythonLaunch.processBuilder(python, sketch, main, null, hotReload = true)

        assertEquals(
            listOf(python.absolutePath, "-m", "processing_py", "run", "--implicit-import", "--hot-reload", main.absolutePath),
            builder.command(),
        )
    }
}
