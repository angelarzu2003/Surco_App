import com.android.build.api.dsl.LibraryExtension
import dev.angel.sonora.buildlogic.configureAndroid
import dev.angel.sonora.buildlogic.libs
import dev.angel.sonora.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("sonora.quality")
        extensions.configure<LibraryExtension> {
            configureAndroid(this)
        }
        dependencies {
            add("implementation", libs.library("kotlinx-coroutines-android"))
            add("testImplementation", libs.library("junit"))
            add("testImplementation", libs.library("kotlinx-coroutines-test"))
            add("testImplementation", libs.library("turbine"))
            // Robolectric: pruebas con Android real (SQLite, Context, Compose) en la JVM, sin emulador.
            add("testImplementation", libs.library("robolectric"))
            add("testImplementation", libs.library("androidx-test-core"))
            add("testImplementation", libs.library("androidx-test-ext-junit"))
            // Pruebas instrumentadas (teléfono o emulador) para lo que la JVM no puede simular.
            add("androidTestImplementation", libs.library("androidx-test-runner"))
            add("androidTestImplementation", libs.library("androidx-test-ext-junit"))
            add("androidTestImplementation", libs.library("kotlinx-coroutines-test"))
        }
    }
}
