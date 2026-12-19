import de.undercouch.gradle.tasks.download.Download
import de.undercouch.gradle.tasks.download.Verify
import org.gradle.process.ExecOperations
import processing.gradle.PlatformUtils
import javax.inject.Inject

plugins {
    base
    alias(libs.plugins.download)
}

val pythonVersion = "3.13.18"
val pythonRelease = "20261215"
val pythonChecksums = mapOf(
    "aarch64-apple-darwin" to "181427362c2020b901e316118aecf7f1c8960a5cba34981c597e2dde35b01793",
    "x86_64-apple-darwin" to "7acd7e68e2acfc14a3ef90b9b542083a098cd2a34372827cc3169482b7516391",
    "x86_64-pc-windows-msvc" to "92289fa6f7d1a60d0f2d16518af4e18061a6a2f9408876ff8b74a7c7e87c212b",
    "x86_64-unknown-linux-gnu" to "f047c0214cc4e037b2189b0d48be9e499bb51d8342fe981d4584b2e1414f9740",
    "aarch64-unknown-linux-gnu" to "afa942232391bfac4d2be350fc27cb5d9cff324ec3f1e6c512d7d3d9d59d8737",
)

val platform = PlatformUtils.detect()
val isWindows = platform.os == "windows"
val pythonTriple = when (platform.os) {
    "macos" -> "${platform.arch}-apple-darwin"
    "windows" -> "${platform.arch}-pc-windows-msvc"
    else -> "${platform.arch}-unknown-linux-gnu"
}
val pythonChecksum = pythonChecksums[pythonTriple]
    ?: throw GradleException("No python-build-standalone build pinned for $pythonTriple")
val pythonArchiveName = "cpython-$pythonVersion+$pythonRelease-$pythonTriple-install_only.tar.gz"
val pythonExecutable = if (isWindows) "python.exe" else "bin/python3"
val pythonLib = if (isWindows) "Lib" else "lib/python${pythonVersion.substringBeforeLast('.')}"

val libprocessingDir = rootProject.file("libprocessing")
val processingPyDir = libprocessingDir.resolve("crates/processing_pyo3")
val pythonArchive = layout.buildDirectory.file("tmp/$pythonArchiveName")
val interpreterDir = layout.buildDirectory.dir("python/interpreter")
val wheelDir = layout.buildDirectory.dir("python/wheel")
val runtimeDir = layout.buildDirectory.dir("python/runtime")

val uv = providers.gradleProperty("uv")
    .orElse(providers.environmentVariable("UV"))
    .orElse("uv")
val tar = if (isWindows) "${System.getenv("SystemRoot")}\\System32\\tar.exe" else "tar"
val cargoBin = File(PlatformUtils.getCargoPath()).parentFile
val buildPath = listOfNotNull(cargoBin?.absolutePath, System.getenv("PATH")).joinToString(File.pathSeparator)

interface ExecOps {
    @get:Inject val execOps: ExecOperations
}
val execOps = objects.newInstance<ExecOps>().execOps

fun extractPythonArchive(into: File) {
    into.deleteRecursively()
    into.mkdirs()
    execOps.exec {
        commandLine(tar, "-xzf", pythonArchive.get().asFile.absolutePath, "-C", into.absolutePath, "--strip-components", "1")
    }
}

val downloadPython by tasks.registering(Download::class) {
    src("https://github.com/astral-sh/python-build-standalone/releases/download/$pythonRelease/${pythonArchiveName.replace("+", "%2B")}")
    dest(pythonArchive)
    overwrite(false)
}

val verifyPython by tasks.registering(Verify::class) {
    dependsOn(downloadPython)
    src(pythonArchive)
    algorithm("SHA-256")
    checksum(pythonChecksum)
}

val extractPython by tasks.registering {
    dependsOn(verifyPython)
    inputs.file(pythonArchive)
    outputs.dir(interpreterDir)
    doLast { extractPythonArchive(interpreterDir.get().asFile) }
}

val buildProcessingPyWheel by tasks.registering(Exec::class) {
    dependsOn(extractPython)
    inputs.files(fileTree(libprocessingDir.resolve("crates")) {
        include("**/src/**")
        include("**/Cargo.toml")
        include("**/build.rs")
        include("processing_pyo3/pyproject.toml")
        include("processing_pyo3/processing_py/**")
    })
    inputs.file(libprocessingDir.resolve("Cargo.toml"))
    inputs.file(libprocessingDir.resolve("Cargo.lock"))
    outputs.dir(wheelDir)
    doFirst { wheelDir.get().asFile.deleteRecursively() }

    environment("PATH", buildPath)
    environment("CARGO_TARGET_DIR", libprocessingDir.resolve("target").absolutePath)
    environment("MATURIN_PEP517_ARGS", "--strip")
    environment("PYTHONDONTWRITEBYTECODE", "1")
    commandLine(
        uv.get(), "build", "--wheel",
        "--python", interpreterDir.get().file(pythonExecutable).asFile.absolutePath,
        "--out-dir", wheelDir.get().asFile.absolutePath,
        processingPyDir.absolutePath
    )
}

val pythonRuntime by tasks.registering {
    group = "build"
    description = "Assembles the bundled Python runtime for the host platform"
    dependsOn(verifyPython, buildProcessingPyWheel)
    val requirements = file("requirements.txt")
    inputs.file(pythonArchive)
    inputs.file(requirements)
    inputs.dir(wheelDir)
    inputs.dir(libprocessingDir.resolve("tools/generate_stubs"))
    inputs.files(fileTree(processingPyDir.resolve("stubs")))
    outputs.dir(runtimeDir)

    doLast {
        val root = runtimeDir.get().asFile
        extractPythonArchive(root)
        val python = root.resolve(pythonExecutable).absolutePath
        val wheels = wheelDir.get().asFile.listFiles { f -> f.extension == "whl" }!!.map { it.absolutePath }
        val install = listOf(uv.get(), "pip", "install", "--python", python, "--no-deps", "--link-mode", "copy")
        execOps.exec {
            commandLine(install + listOf("--require-hashes", "--only-binary", ":all:", "-r", requirements.absolutePath))
        }
        execOps.exec {
            commandLine(install + wheels)
        }
        val packageDir = root.resolve("$pythonLib/site-packages/processing_py")
        val extension = packageDir.listFiles { f -> f.name.startsWith("processing_py.") && (f.extension == "so" || f.extension == "pyd") }!!.single()
        val stubSourceDir = processingPyDir.resolve("processing_py")
        stubSourceDir.listFiles { f -> f.extension == "pyi" }!!.forEach { it.delete() }
        execOps.exec {
            workingDir = libprocessingDir
            environment("PATH", buildPath)
            environment("CARGO_TARGET_DIR", libprocessingDir.resolve("target").absolutePath)
            commandLine(PlatformUtils.getCargoPath(), "run", "--release", "-p", "generate_stubs", "--", extension.absolutePath)
        }
        stubSourceDir.listFiles { f -> f.extension == "pyi" }!!.forEach { it.copyTo(packageDir.resolve(it.name), overwrite = true) }
        execOps.exec {
            commandLine(python, "-m", "compileall", "-q", "-j", "0", "--invalidation-mode", "unchecked-hash",
                root.resolve(pythonLib).absolutePath)
        }
        if (!isWindows) {
            val relocatable = "#!/bin/sh\n'''exec' \"\$(dirname -- \"\$(realpath -- \"\$0\")\")/python3\" \"\$0\" \"\$@\"\n' '''"
            root.resolve("bin").listFiles()!!.filter { it.isFile && it.length() < 1_000_000 }.forEach { script ->
                val lines = script.readLines()
                val header = when {
                    lines.firstOrNull() == "#!$python" -> 1
                    lines.firstOrNull() == "#!/bin/sh" && lines.getOrNull(1)?.contains(python) == true -> 3
                    else -> 0
                }
                if (header > 0) {
                    script.writeText((listOf(relocatable) + lines.drop(header)).joinToString("\n", postfix = "\n"))
                }
            }
        }
    }
}

tasks.named("assemble") {
    dependsOn(pythonRuntime)
}
