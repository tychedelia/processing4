package processing.mode.python

import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.CompletionCapabilities
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemCapabilities
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.ConfigurationParams
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticCapabilities
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DocumentDiagnosticParams
import org.eclipse.lsp4j.HoverCapabilities
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.MarkupKind
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.SignatureHelp
import org.eclipse.lsp4j.SignatureHelpCapabilities
import org.eclipse.lsp4j.SignatureHelpParams
import org.eclipse.lsp4j.SignatureInformationCapabilities
import org.eclipse.lsp4j.TextDocumentClientCapabilities
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.WorkspaceClientCapabilities
import org.eclipse.lsp4j.WorkspaceFolder
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class TyServer(executable: File, root: File, private val settings: () -> Map<String, Any>) : LanguageClient {
    private val process: Process = ProcessBuilder(executable.absolutePath, "server")
        .directory(root)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()

    private val server: LanguageServer

    init {
        val launcher = LSPLauncher.createClientLauncher(this, process.inputStream, process.outputStream)
        server = launcher.remoteProxy
        launcher.startListening()
        val params = InitializeParams().apply {
            processId = ProcessHandle.current().pid().toInt()
            workspaceFolders = listOf(WorkspaceFolder(root.toURI().toString(), root.name))
            capabilities = ClientCapabilities().apply {
                workspace = WorkspaceClientCapabilities().apply { configuration = true }
                textDocument = TextDocumentClientCapabilities().apply {
                    diagnostic = DiagnosticCapabilities()
                    hover = HoverCapabilities(listOf(MarkupKind.PLAINTEXT), false)
                    signatureHelp = SignatureHelpCapabilities(
                        SignatureInformationCapabilities(listOf(MarkupKind.PLAINTEXT)).apply { activeParameterSupport = true },
                        false,
                    )
                    completion = CompletionCapabilities(
                        CompletionItemCapabilities().apply { documentationFormat = listOf(MarkupKind.PLAINTEXT) },
                    )
                }
            }
        }
        server.initialize(params).get(30, TimeUnit.SECONDS)
        server.initialized(InitializedParams())
    }

    val isAlive: Boolean get() = process.isAlive

    fun open(uri: String, text: String, version: Int) {
        server.textDocumentService.didOpen(DidOpenTextDocumentParams(TextDocumentItem(uri, "python", version, text)))
    }

    fun change(uri: String, text: String, version: Int) {
        server.textDocumentService.didChange(
            DidChangeTextDocumentParams(
                VersionedTextDocumentIdentifier(uri, version),
                listOf(TextDocumentContentChangeEvent(text)),
            )
        )
    }

    fun close(uri: String) {
        server.textDocumentService.didClose(DidCloseTextDocumentParams(TextDocumentIdentifier(uri)))
    }

    fun diagnostics(uri: String): CompletableFuture<List<Diagnostic>> =
        server.textDocumentService.diagnostic(DocumentDiagnosticParams(TextDocumentIdentifier(uri))).thenApply { report ->
            if (report.isRelatedFullDocumentDiagnosticReport) report.relatedFullDocumentDiagnosticReport.items else emptyList()
        }

    fun hover(uri: String, position: Position): CompletableFuture<String?> =
        server.textDocumentService.hover(HoverParams(TextDocumentIdentifier(uri), position)).thenApply { hover ->
            hover?.contents?.takeIf { it.isRight }?.right?.value
        }

    fun signature(uri: String, position: Position): CompletableFuture<SignatureHelp?> =
        server.textDocumentService.signatureHelp(SignatureHelpParams(TextDocumentIdentifier(uri), position)).thenApply { it }

    fun completion(uri: String, position: Position): CompletableFuture<List<CompletionItem>> =
        server.textDocumentService.completion(CompletionParams(TextDocumentIdentifier(uri), position)).thenApply { found ->
            if (found == null) emptyList() else if (found.isLeft) found.left else found.right.items
        }

    fun shutdown() {
        runCatching {
            server.shutdown().get(2, TimeUnit.SECONDS)
            server.exit()
        }
        process.destroy()
    }

    override fun configuration(params: ConfigurationParams): CompletableFuture<List<Any>> =
        CompletableFuture.completedFuture(params.items.map { mapOf("configuration" to settings(), "completions" to mapOf("autoImport" to false)) })

    override fun telemetryEvent(event: Any?) {}

    override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) {}

    override fun showMessage(message: MessageParams) {}

    override fun showMessageRequest(request: ShowMessageRequestParams): CompletableFuture<MessageActionItem?> =
        CompletableFuture.completedFuture(null)

    override fun logMessage(message: MessageParams) {}
}
