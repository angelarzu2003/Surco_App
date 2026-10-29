import dev.angel.sonora.buildlogic.libs
import dev.angel.sonora.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Un módulo de funcionalidad: pantalla(s) Compose + ViewModel con Hilt.
 * Solo depende del dominio y de la UI común, nunca de otra funcionalidad ni de la capa de datos.
 */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("sonora.android.library")
        pluginManager.apply("sonora.android.compose")
        pluginManager.apply("sonora.android.hilt")
        dependencies {
            add("implementation", project(":core:domain"))
            add("implementation", project(":core:ui"))
            add("implementation", libs.library("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.library("androidx-navigation-compose"))
            add("implementation", libs.library("hilt-lifecycle-viewmodel-compose"))
            add("testImplementation", project(":core:testing"))
        }
    }
}
