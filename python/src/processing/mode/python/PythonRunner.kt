package processing.mode.python

import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class PythonRunner(
    private val builder: ProcessBuilder,
    private val out: (String) -> Unit,
    private val err: (String) -> Unit,
    private val onError: (PythonError) -> Unit,
    private val onExit: (Int) -> Unit,
) {
    @Volatile
    private var process: Process? = null

    @Volatile
    var stopped = false
        private set

    fun start() {
        val process = builder.start()
        this.process = process
        process.outputStream.close()
        val parser = TracebackParser { if (!stopped) onError(it) }
        val stdout = pump("Python sketch stdout", process.inputStream, out, null)
        val stderr = pump("Python sketch stderr", process.errorStream, err, parser::accept)
        thread(isDaemon = true, name = "Python sketch exit") {
            val code = process.waitFor()
            stdout.join(STREAM_DRAIN_MILLIS)
            stderr.join(STREAM_DRAIN_MILLIS)
            onExit(code)
        }
    }

    fun stop() {
        stopped = true
        val process = process ?: return
        val descendants = process.descendants().toList()
        process.destroy()
        descendants.forEach { it.destroy() }
        thread(isDaemon = true, name = "Python sketch stop") {
            if (!process.waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
            descendants.filter { it.isAlive }.forEach { it.destroyForcibly() }
        }
    }

    fun isAlive(): Boolean = process?.isAlive == true

    private fun pump(
        name: String,
        stream: InputStream,
        sink: (String) -> Unit,
        lines: ((String) -> Unit)?,
    ): Thread = thread(isDaemon = true, name = name) {
        val pending = StringBuilder()
        try {
            InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count == -1) break
                    val chunk = String(buffer, 0, count)
                    sink(chunk)
                    if (lines != null) {
                        pending.append(chunk)
                        var newline = pending.indexOf("\n")
                        while (newline != -1) {
                            lines(pending.substring(0, newline).removeSuffix("\r"))
                            pending.delete(0, newline + 1)
                            newline = pending.indexOf("\n")
                        }
                    }
                }
            }
        } catch (_: IOException) {
        }
        if (lines != null && pending.isNotEmpty()) {
            lines(pending.toString())
        }
    }

    private companion object {
        const val KILL_GRACE_SECONDS = 2L
        const val STREAM_DRAIN_MILLIS = 1000L
    }
}
