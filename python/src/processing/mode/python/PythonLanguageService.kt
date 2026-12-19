package processing.mode.python

import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.SignatureHelp
import processing.app.Platform
import processing.app.SketchCode
import java.awt.EventQueue
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.Timer

class PythonLanguageService(private val editor: PythonEditor, private val mode: PythonMode) {
    private data class Tab(val index: Int, val uri: String, val text: String, val lineOffset: Int)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Python language service").apply { isDaemon = true } }
    private val timer = Timer(POLL_MS) { poll() }
    private var sent: List<Tab>? = null
    private var seen: List<Tab>? = null
    private var changed = 0L
    private var shown: List<PythonProblem> = emptyList()
    private var held: List<PythonProblem> = emptyList()

    private var server: TyServer? = null
    private var serverRoot: File? = null
    private val versions = mutableMapOf<String, Int>()
    private val opened = mutableMapOf<String, String>()

    fun start() {
        timer.start()
    }

    fun dispose() {
        timer.stop()
        worker.submit { stopServer() }
        worker.shutdown()
    }

    private fun poll() {
        val tabs = snapshot() ?: return
        val now = System.currentTimeMillis()
        if (tabs != seen) {
            seen = tabs
            changed = now
            return
        }
        if (tabs == sent || now - changed < SETTLE_MS) return
        sent = tabs
        val root = editor.sketch.folder
        worker.submit {
            runCatching { check(root, tabs) }.getOrNull()?.thenAccept { problems ->
                EventQueue.invokeLater {
                    if (snapshot() == tabs) {
                        val (unfinished, ready) = problems.partition { underCaret(it) && shown.none { old -> old.sameAs(it) } }
                        held = unfinished
                        show(ready)
                    } else {
                        sent = null
                    }
                }
            }
        }
    }

    fun caretMoved() {
        if (held.isEmpty() || held.any { underCaret(it) } || snapshot() != sent) return
        val problems = shown + held
        held = emptyList()
        show(problems)
    }

    private fun show(problems: List<PythonProblem>) {
        shown = problems
        editor.setProblemList(problems)
    }

    private fun underCaret(problem: PythonProblem): Boolean {
        val textarea = editor.textArea
        val line = textarea.caretLine
        return problem.contains(editor.sketch.currentCodeIndex, line, textarea.caretPosition - textarea.getLineStartOffset(line))
    }

    fun hover(line: Int, column: Int): CompletableFuture<String?> = request(line, column, TyServer::hover)

    fun signature(line: Int, column: Int): CompletableFuture<SignatureHelp?> = request(line, column, TyServer::signature)

    fun completion(line: Int, column: Int): CompletableFuture<List<CompletionItem>?> = request(line, column, TyServer::completion)

    private fun <T> request(
        line: Int,
        column: Int,
        send: (TyServer, String, Position) -> CompletableFuture<T>,
    ): CompletableFuture<T?> {
        val result = CompletableFuture<T?>()
        val tabs = snapshot()
        if (tabs == null || worker.isShutdown) return CompletableFuture.completedFuture(null)
        val tab = tabs[editor.sketch.currentCodeIndex]
        val root = editor.sketch.folder
        worker.submit {
            runCatching {
                val server = sync(root, tabs)
                if (server == null) {
                    result.complete(null)
                } else {
                    send(server, tab.uri, Position(line + tab.lineOffset, column))
                        .orTimeout(REQUEST_SECONDS, TimeUnit.SECONDS)
                        .whenComplete { value, _ -> result.complete(value) }
                }
            }.onFailure { result.complete(null) }
        }
        return result
    }

    private fun snapshot(): List<Tab>? {
        val sketch = editor.sketch ?: return null
        return sketch.code.mapIndexed { index, code ->
            val prefix = if (index == 0) IMPLICIT_IMPORT else ""
            Tab(index, code.file.toURI().toString(), prefix + text(code), if (index == 0) 1 else 0)
        }
    }

    private fun text(code: SketchCode): String {
        val document = code.document ?: return code.program
        return document.getText(0, document.length)
    }

    private fun check(root: File, tabs: List<Tab>): CompletableFuture<List<PythonProblem>> {
        val server = sync(root, tabs) ?: return CompletableFuture.completedFuture(emptyList())
        val requests = tabs.map { it to server.diagnostics(it.uri) }
        return CompletableFuture.allOf(*requests.map { it.second }.toTypedArray())
            .orTimeout(REQUEST_SECONDS, TimeUnit.SECONDS)
            .thenApply {
                requests.flatMap { (tab, request) ->
                    request.join().mapNotNull { PythonProblem.from(it, tab.index, tab.lineOffset) }
                }
            }
    }

    private fun sync(root: File, tabs: List<Tab>): TyServer? {
        val server = server(root) ?: return null

        val uris = tabs.map { it.uri }.toSet()
        opened.keys.filter { it !in uris }.forEach {
            server.close(it)
            opened.remove(it)
            versions.remove(it)
        }
        for (tab in tabs) {
            val previous = opened[tab.uri]
            if (previous == tab.text) continue
            val version = (versions[tab.uri] ?: 0) + 1
            versions[tab.uri] = version
            if (previous == null) server.open(tab.uri, tab.text, version) else server.change(tab.uri, tab.text, version)
            opened[tab.uri] = tab.text
        }
        return server
    }

    private fun server(root: File): TyServer? {
        val existing = server
        if (existing != null && existing.isAlive && root == serverRoot) return existing
        stopServer()
        val interpreter = runCatching { mode.resolveInterpreter().executable }.getOrNull()
        val executable = PythonInterpreter.languageServer(mode.folder, interpreter, Platform.isWindows())
            ?: return null
        val started = TyServer(executable, root) { settings(interpreter) }
        server = started
        serverRoot = root
        return started
    }

    private fun settings(interpreter: File?): Map<String, Any> {
        val environment = mutableMapOf<String, Any>()
        interpreter?.let { environment["python"] = it.absolutePath }
        mode.modulePath()?.takeIf { it.isNotBlank() }?.let { environment["extra-paths"] = it.split(File.pathSeparator) }
        return mapOf("environment" to environment)
    }

    private fun stopServer() {
        server?.shutdown()
        server = null
        serverRoot = null
        opened.clear()
        versions.clear()
    }

    companion object {
        const val IMPLICIT_IMPORT = "from processing_py import *\n"
        private const val POLL_MS = 100
        private const val SETTLE_MS = 650L
        private const val REQUEST_SECONDS = 10L
    }
}
