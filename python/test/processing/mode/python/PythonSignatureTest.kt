package processing.mode.python

import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PythonSignatureTest {
    private fun callAt(marked: String): String? = PythonSignature.callName(marked.replace("|", ""), marked.indexOf('|'))

    @Test
    fun findsTheEnclosingCall() {
        assertEquals("ellipse", callAt("ellipse(10, |"))
        assertEquals("sin", callAt("ellipse(sin(|), 2)"))
        assertEquals("ellipse", callAt("ellipse(sin(1), |2)"))
        assertEquals("ellipse", callAt("ellipse((1 + |2), 3)"))
        assertEquals("ellipse", callAt("ellipse([1, |2], 3)"))
        assertEquals("load_image", callAt("load_image('|a.png')"))
        assertEquals("load_image", callAt("load_image('a|"))
        assertEquals("resize", callAt("img.resize(\n    10,\n    |"))
    }

    @Test
    fun ignoresTextThatIsNotACall() {
        assertNull(callAt("ellipse(1, 2)|"))
        assertNull(callAt("def draw(|"))
        assertNull(callAt("if (|"))
        assertNull(callAt("# ellipse(|"))
        assertNull(callAt("text = 'ellipse(|"))
        assertNull(callAt("a = \"\"\"rect(\n|"))
        assertEquals("text", callAt("text(\")\", |"))
        assertEquals("text", callAt("text('it\\'s (', |"))
    }

    @Test
    fun hintsShowNamesAndTheCurrentArgument() {
        val parameters = listOf("cx: SupportsFloat | SupportsIndex", "cy: SupportsFloat | SupportsIndex", "mode: str = \"a, b\"")
        assertEquals("ellipse(cx, cy, mode=\"a, b\")  \u2192  cy", PythonSignature.hint("ellipse", parameters, 1))
        assertEquals("ellipse(cx, cy, mode=\"a, b\")", PythonSignature.hint("ellipse", parameters, 9))
        assertEquals("no_loop()", PythonSignature.completionLabel("no_loop", "def no_loop() -> None", true))
        assertNull(PythonSignature.hint("rect", listOf("*args"), 0))
    }

    @Test
    fun hoverSimplifiesTypesAndEscapesHtml() {
        val html = PythonSignature.hoverHtml(
            "def load_image(\n    image_file: str,\n    size: SupportsIndex\n) -> Image\n---------------------------------------------\nLoads <an> image.\n\nMore.\n"
        )
        assertEquals("<b>def&nbsp;load_image(image_file:&nbsp;str,&nbsp;size:&nbsp;int)&nbsp;-&gt;&nbsp;Image</b><br>Loads &lt;an&gt; image.", html)
    }

    @Test
    fun problemMessagesKeepTheFirstLineWithPlainTypes() {
        assertEquals(
            "Argument to function `line` is incorrect: Expected `float`, found `\"a\"`",
            PythonSignature.problemMessage(
                "Argument to function `line` is incorrect: Expected `SupportsFloat | SupportsIndex`, found `Literal[\"a\"]`\n\ninfo: type `Literal[\"a\"]` is not assignable"
            ),
        )
    }

    @Test
    fun completionKeepsPrefixMatchesOnly() {
        fun item(name: String, detail: String, itemKind: CompletionItemKind, order: String) =
            CompletionItem(name).apply { this.detail = detail; kind = itemKind; sortText = order }
        val items = listOf(
            item("ellipse", "def ellipse(cx: SupportsFloat, cy: SupportsFloat) -> None", CompletionItemKind.Function, "0"),
            item("elli", "int", CompletionItemKind.Variable, "1"),
            item("PREMULTIPLIED", "BlendMode", CompletionItemKind.Constant, "2"),
            item("ELLIPSIS (import token)", "int", CompletionItemKind.Constant, "3"),
        )
        val found = PythonCompletion.matching(items, "elli")
        assertEquals(listOf("ellipse(cx, cy)"), found.map { it.label })
        assertEquals(listOf("ellipse"), found.map { it.completionString })
    }

    @Test
    fun completionWordStopsAtNumbersAndBlanks() {
        assertEquals("elli", PythonTextArea.completionWord("    elli"))
        assertEquals("", PythonTextArea.completionWord("    img."))
        assertEquals("re", PythonTextArea.completionWord("a[0].re"))
        assertNull(PythonTextArea.completionWord("    "))
        assertNull(PythonTextArea.completionWord("x = 1."))
        assertNull(PythonTextArea.completionWord("x = 12"))
    }
}
