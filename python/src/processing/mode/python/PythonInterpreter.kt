package processing.mode.python

import processing.utils.SketchException
import java.io.File

object PythonInterpreter {
    const val INTERPRETER_PREF = "python.interpreter"
    const val MODULE_PATH_PREF = "python.path"
    const val ENV_FALLBACK = "PROCESSING_PYTHON"

    enum class Source { PREFERENCE, BUNDLED, ENVIRONMENT }

    data class Resolved(val executable: File, val source: Source)

    fun resolve(
        preference: String?,
        modeFolder: File,
        env: Map<String, String>,
        windows: Boolean,
    ): Resolved {
        if (!preference.isNullOrBlank()) {
            val executable = executableIn(File(preference.trim()), windows)
                ?: throw SketchException("The Python interpreter set in $INTERPRETER_PREF does not exist: $preference", false)
            return Resolved(executable, Source.PREFERENCE)
        }
        executableIn(File(modeFolder, "runtime"), windows)?.let {
            return Resolved(it, Source.BUNDLED)
        }
        env[ENV_FALLBACK]?.takeIf { it.isNotBlank() }?.let { fallback ->
            val executable = executableIn(File(fallback.trim()), windows)
                ?: throw SketchException("The Python interpreter set in $ENV_FALLBACK does not exist: $fallback", false)
            return Resolved(executable, Source.ENVIRONMENT)
        }
        throw SketchException("Could not find the Python runtime. Please reinstall Processing.", false)
    }

    fun languageServer(modeFolder: File, interpreter: File?, windows: Boolean): File? {
        val name = if (windows) "ty.exe" else "ty"
        val bundled = File(modeFolder, if (windows) "runtime/Scripts/$name" else "runtime/bin/$name")
        if (bundled.isFile) return bundled
        return interpreter?.parentFile?.let { File(it, name) }?.takeIf { it.isFile }
    }

    fun executableIn(location: File, windows: Boolean): File? {
        if (location.isFile) return location
        if (!location.isDirectory) return null
        val candidates = if (windows) {
            listOf("python.exe", "Scripts/python.exe")
        } else {
            listOf("bin/python3", "bin/python")
        }
        return candidates.map { File(location, it) }.firstOrNull { it.isFile }
    }
}
