package processing.mode.python

import processing.app.Base
import processing.app.Mode
import processing.app.Platform
import processing.app.Preferences
import processing.app.syntax.TokenMarker
import processing.app.ui.Editor
import processing.app.ui.EditorState
import java.io.File

class PythonMode(base: Base, folder: File) : Mode(base, folder) {
    override fun getTitle(): String = "Python"

    override fun createEditor(base: Base, path: String?, state: EditorState?): Editor =
        PythonEditor(base, path, state, this)

    override fun getDefaultExtension(): String = "py"

    override fun getExtensions(): Array<String> = arrayOf("py")

    override fun getIgnorable(): Array<String> = arrayOf("__pycache__", ".venv")

    override fun createTokenMarker(): TokenMarker = PythonTokenMarker()

    fun resolveInterpreter(): PythonInterpreter.Resolved =
        PythonInterpreter.resolve(
            Preferences.get(PythonInterpreter.INTERPRETER_PREF),
            folder,
            System.getenv(),
            Platform.isWindows(),
        )

    fun modulePath(): String? = Preferences.get(PythonInterpreter.MODULE_PATH_PREF)
}
