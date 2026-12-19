package processing.mode.python

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PythonRunnerTest {
    private val interpreter: File? = System.getenv(PythonInterpreter.ENV_FALLBACK)
        ?.let { PythonInterpreter.executableIn(File(it), windows = System.getProperty("os.name").startsWith("Windows")) }

    private class Run(builder: ProcessBuilder) {
        val out = StringBuffer()
        val err = StringBuffer()
        val errors = mutableListOf<PythonError>()
        val exit = CompletableFuture<Int>()
        val runner = PythonRunner(
            builder,
            out = { out.append(it) },
            err = { err.append(it) },
            onError = { synchronized(errors) { errors += it } },
            onExit = { exit.complete(it) },
        )
    }

    private fun sketch(name: String, vararg files: Pair<String, String>): File {
        val folder = File(createTempDirectory("python-runner").toFile(), name)
        folder.mkdirs()
        for ((file, text) in files) File(folder, file).writeText(text.trimIndent())
        return folder
    }

    private fun start(folder: File): Run {
        val python = interpreter
        assumeTrue(python != null, "set ${PythonInterpreter.ENV_FALLBACK} to run sketches")
        val run = Run(PythonLaunch.processBuilder(python!!, folder, File(folder, "${folder.name}.py"), null))
        run.runner.start()
        return run
    }

    @Test
    fun runsSketchWithDataFolder() {
        val folder = sketch(
            "foo",
            "foo.py" to """
                from processing_py import *

                def setup():
                    size(120, 120)
                    img = load_image("dot.png")
                    print("loaded", img.width, img.height)

                def draw():
                    background(200)
                    print("frame", frame_count)
                    if frame_count >= 2:
                        exit_sketch()
            """,
        )
        File(folder, "data").mkdirs()
        ImageIO.write(BufferedImage(3, 5, BufferedImage.TYPE_INT_ARGB), "png", File(folder, "data/dot.png"))

        val run = start(folder)

        assertEquals(0, run.exit.get(60, TimeUnit.SECONDS), run.err.toString())
        assertContains(run.out, "loaded 3 5")
        assertContains(run.out, "frame 2")
        assertTrue(run.errors.isEmpty(), run.err.toString())
    }

    @Test
    fun reportsErrorInSketchTab() {
        val folder = sketch(
            "bad",
            "bad.py" to """
                from processing_py import *
                from helper import step

                def setup():
                    size(120, 120)

                def draw():
                    step(frame_count)
            """,
            "helper.py" to """
                def step(n):
                    values = [1, 2]
                    return values[n + 5]
            """,
        )

        val run = start(folder)

        assertTrue(run.exit.get(60, TimeUnit.SECONDS) != 0)
        val error = synchronized(run.errors) { run.errors.single() }
        assertEquals("IndexError: list index out of range", error.message)
        val sources = listOf(File(folder, "bad.py"), File(folder, "helper.py"))
        assertEquals(SourceLocation(1, 2), error.locate(sources))
    }

    @Test
    fun stopKillsRunningSketch() {
        val folder = sketch(
            "forever",
            "forever.py" to """
                from processing_py import *

                def setup():
                    size(120, 120)
                    print("started")

                def draw():
                    background(frame_count % 255)
            """,
        )

        val run = start(folder)
        val deadline = System.currentTimeMillis() + 60_000
        while (!run.out.contains("started") && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertContains(run.out, "started")

        run.runner.stop()

        run.exit.get(10, TimeUnit.SECONDS)
        assertTrue(!run.runner.isAlive())
        assertTrue(run.errors.isEmpty())
    }
}
