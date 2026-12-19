package processing.mode.python

import java.io.File

object PythonLaunch {
    private val scrubbed = setOf(
        "PYTHONHOME",
        "PYTHONPATH",
        "VIRTUAL_ENV",
        "PYTHONSTARTUP",
        "PYTHONUSERBASE",
        "__PYVENV_LAUNCHER__",
    )

    fun command(interpreter: File, mainFile: File, hotReload: Boolean = false): List<String> =
        listOf(interpreter.absolutePath, "-m", "processing_py", "run", "--implicit-import") +
            (if (hotReload) listOf("--hot-reload") else emptyList()) +
            mainFile.absolutePath

    fun configureEnvironment(env: MutableMap<String, String>, sketchFolder: File, modulePath: String?) {
        env.keys.filter { isScrubbed(it) }.forEach { env.remove(it) }
        env["PYTHONUNBUFFERED"] = "1"
        env["PYTHONDONTWRITEBYTECODE"] = "1"
        env["PYTHONUTF8"] = "1"
        env["PYTHONNOUSERSITE"] = "1"
        env["NO_COLOR"] = "1"
        env["PROCESSING_ASSET_ROOT"] = File(sketchFolder, "data").absolutePath
        if (!modulePath.isNullOrBlank()) {
            env["PYTHONPATH"] = modulePath.trim()
        }
    }

    fun isScrubbed(name: String): Boolean {
        val upper = name.uppercase()
        return upper in scrubbed || upper.startsWith("CONDA_")
    }

    fun processBuilder(
        interpreter: File,
        sketchFolder: File,
        mainFile: File,
        modulePath: String?,
        hotReload: Boolean = false,
    ): ProcessBuilder {
        val builder = ProcessBuilder(command(interpreter, mainFile, hotReload))
        builder.directory(sketchFolder)
        configureEnvironment(builder.environment(), sketchFolder, modulePath)
        return builder
    }
}
