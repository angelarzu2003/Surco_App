import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import dev.angel.sonora.buildlogic.CargoHostTask
import dev.angel.sonora.buildlogic.CargoNdkTask
import dev.angel.sonora.buildlogic.UniffiBindgenTask
import dev.angel.sonora.buildlogic.hostLibraryName
import dev.angel.sonora.buildlogic.libs
import dev.angel.sonora.buildlogic.sonoraAbis
import dev.angel.sonora.buildlogic.sonoraCertSha256
import dev.angel.sonora.buildlogic.versionInt
import dev.angel.sonora.buildlogic.versionString
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

/**
 * Módulo Android con un crate de Rust en `rust/`: lo compila con cargo-ndk para cada ABI, genera los enlaces
 * Kotlin con UniFFI y compila también la versión de escritorio para que las pruebas JVM llamen al código real.
 *
 * ABIs: las de [sonoraAbis] (la app empaqueta las mismas).
 */
class RustConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("sonora.android.library")
        val crate = layout.projectDirectory.dir("rust")
        val crateName = "sonora_engine"
        val sources = files(crate.dir("src"), crate.file("Cargo.toml"), crate.file("Cargo.lock"), crate.file("uniffi.toml"))

        extensions.configure<LibraryExtension> {
            ndkVersion = libs.versionString("ndk")
        }
        val components = extensions.getByType<LibraryAndroidComponentsExtension>()

        val host = tasks.register<CargoHostTask>("cargoBuildHost") {
            this.sources.from(sources)
            crateDir.set(crate)
            this.crateName.set(crateName)
            outputDir.set(layout.buildDirectory.dir("rust/host"))
        }
        val bindings = tasks.register<UniffiBindgenTask>("generateUniffiBindings") {
            library.set(host.flatMap { it.outputDir.file(hostLibraryName(crateName)) })
            config.from(crate.file("uniffi.toml"))
            crateDir.set(crate)
            outputDir.set(layout.buildDirectory.dir("generated/uniffi/kotlin"))
        }

        components.onVariants { variant ->
            // Una compilación por variante: solo la de producción lleva la huella de la llave (debug se firma con
            // otra y quedaría bloqueada). Cada una con su carpeta de cargo, para no recompilar al alternar.
            val release = variant.buildType == "release"
            val android = tasks.register<CargoNdkTask>("cargoBuildAndroid${variant.name.replaceFirstChar { it.uppercase() }}") {
                this.sources.from(sources)
                crateDir.set(crate)
                this.abis.set(sonoraAbis())
                minSdk.set(libs.versionInt("minSdk"))
                ndkPath.set(components.sdkComponents.ndkDirectory.map { it.asFile.absolutePath })
                certSha256.set(provider { if (release) sonoraCertSha256() else "" })
                targetDirName.set("android-${variant.name}")
                outputDir.set(layout.buildDirectory.dir("rust/jniLibs/${variant.name}"))
            }
            variant.sources.jniLibs?.addGeneratedSourceDirectory(android, CargoNdkTask::outputDir)
            variant.sources.kotlin?.addGeneratedSourceDirectory(bindings, UniffiBindgenTask::outputDir)
        }

        // Las pruebas JVM cargan la librería de escritorio con JNA.
        tasks.withType<Test>().configureEach {
            dependsOn(host)
            val dir = host.flatMap { it.outputDir }
            jvmArgumentProviders.add { listOf("-Djna.library.path=${dir.get().asFile.absolutePath}") }
        }
    }
}
