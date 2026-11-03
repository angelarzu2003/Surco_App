package dev.angel.sonora.buildlogic

import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** `cargo` del PATH o, si Gradle no lo ve (daemon iniciado desde el IDE), el de `~/.cargo/bin`. */
internal fun cargoExecutable(): String {
    val home = File(System.getProperty("user.home"), ".cargo/bin")
    val local = listOf("cargo.exe", "cargo").map { File(home, it) }.firstOrNull { it.isFile }
    return local?.absolutePath ?: "cargo"
}

/** Nombre de la librería dinámica del crate en la máquina que compila (para pruebas JVM y para UniFFI). */
internal fun hostLibraryName(crate: String): String {
    val os = System.getProperty("os.name").lowercase()
    return when {
        os.contains("win") -> "$crate.dll"
        os.contains("mac") -> "lib$crate.dylib"
        else -> "lib$crate.so"
    }
}

/** Compila el crate para Android con cargo-ndk; deja `<abi>/lib<crate>.so` listo para jniLibs. */
abstract class CargoNdkTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val ndkPath: Property<String>

    /** Huella del certificado de producción que el motor exige para desbloquearse (vacía: sin bloqueo). */
    @get:Input
    abstract val certSha256: Property<String>

    /** Carpeta de cargo propia (`rust/target/<nombre>`): cambiar la huella no invalida la otra variante. */
    @get:Input
    abstract val targetDirName: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec {
            workingDir = crateDir.get().asFile
            environment("ANDROID_NDK_HOME", ndkPath.get())
            environment("CARGO_TARGET_DIR", File(crateDir.get().asFile, "target/${targetDirName.get()}").absolutePath)
            val cert = certSha256.get().replace(":", "").trim().lowercase()
            if (cert.isNotEmpty()) environment("SONORA_CERT_SHA256", cert)
            val targets = abis.get().flatMap { listOf("-t", it) }
            commandLine(
                listOf(cargoExecutable(), "ndk") + targets +
                    listOf("--platform", minSdk.get().toString(), "-o", out.absolutePath, "build", "--release"),
            )
        }
    }
}

/** Compila el crate para la máquina actual: las pruebas JVM lo cargan con JNA y UniFFI lee de ahí la interfaz. */
abstract class CargoHostTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:Input
    abstract val crateName: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val crate = crateDir.get().asFile
        exec.exec {
            workingDir = crate
            // UniFFI lee la interfaz de los símbolos de esta librería y en Linux `strip` los borra. No va en la app.
            environment("CARGO_PROFILE_RELEASE_STRIP", "false")
            commandLine(cargoExecutable(), "build", "--release", "--lib")
        }
        val name = hostLibraryName(crateName.get())
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        File(crate, "target/release/$name").copyTo(File(out, name), overwrite = true)
    }
}

/** Genera los enlaces Kotlin (JNA) a partir de la librería compilada, en modo "library" de UniFFI. */
abstract class UniffiBindgenTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val library: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val config: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun generate() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec {
            workingDir = crateDir.get().asFile
            commandLine(
                cargoExecutable(), "run", "--release", "--quiet", "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
                "generate", "--library", library.get().asFile.absolutePath,
                "--language", "kotlin", "--out-dir", out.absolutePath, "--no-format",
            )
        }
    }
}
