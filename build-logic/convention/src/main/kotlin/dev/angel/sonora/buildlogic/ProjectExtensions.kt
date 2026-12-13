package dev.angel.sonora.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType

val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun VersionCatalog.versionInt(alias: String): Int =
    findVersion(alias).get().requiredVersion.toInt()

fun VersionCatalog.versionString(alias: String): String =
    findVersion(alias).get().requiredVersion

fun VersionCatalog.library(alias: String) = findLibrary(alias).get()

private fun Project.javaVersion(): JavaVersion =
    JavaVersion.toVersion(libs.versionInt("javaTarget"))

/** Ajustes comunes a la app: SDK, Java y pruebas. Los números viven en libs.versions.toml. */
internal fun Project.configureAndroid(extension: ApplicationExtension) = with(extension) {
    // Con la versión menor (37.2): Compose 1.13, Coil 3.7 y Backdrop 2.0.2 la piden.
    compileSdk {
        version = release(libs.versionInt("compileSdk")) { minorApiLevel = libs.versionInt("compileSdkMinor") }
    }
    defaultConfig.minSdk = libs.versionInt("minSdk")
    defaultConfig.ndk.abiFilters += sonoraAbis()
    compileOptions.sourceCompatibility = javaVersion()
    compileOptions.targetCompatibility = javaVersion()
    testOptions.unitTests.isReturnDefaultValues = true
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { it.configureTests() }
}

/** Ajustes comunes a los módulos de librería. */
internal fun Project.configureAndroid(extension: LibraryExtension) = with(extension) {
    // Con la versión menor (37.2): Compose 1.13, Coil 3.7 y Backdrop 2.0.2 la piden.
    compileSdk {
        version = release(libs.versionInt("compileSdk")) { minorApiLevel = libs.versionInt("compileSdkMinor") }
    }
    defaultConfig.minSdk = libs.versionInt("minSdk")
    defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    compileOptions.sourceCompatibility = javaVersion()
    compileOptions.targetCompatibility = javaVersion()
    testOptions.unitTests.isReturnDefaultValues = true
    // Robolectric necesita los recursos y el manifiesto fusionado.
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { it.configureTests() }
}

private fun Test.configureTests() {
    jvmArgs(ROBOLECTRIC_JVM_ARGS)
    // Los módulos que todavía no tienen pruebas no deben romper `gradlew test`.
    failOnNoDiscoveredTests.set(false)
}

/** Robolectric toca internos de java.io que el JDK 17+ ya no expone por defecto. */
private val ROBOLECTRIC_JVM_ARGS = listOf(
    "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
    "--add-opens=java.base/java.io=ALL-UNNAMED",
    "--add-opens=java.base/java.lang=ALL-UNNAMED",
)

/**
 * ABIs que se compilan y empaquetan: el motor en Rust solo existe para estas, así que la app no debe instalarse
 * en otras. Por defecto el teléfono (arm64) y el emulador (x86_64); `-Psonora.abis=...` para cambiarlas.
 */
fun Project.sonoraAbis(): List<String> =
    providers.gradleProperty("sonora.abis").orElse(DEFAULT_ABIS).get().split(',').map(String::trim).filter(String::isNotEmpty)

private const val DEFAULT_ABIS = "arm64-v8a,x86_64"
