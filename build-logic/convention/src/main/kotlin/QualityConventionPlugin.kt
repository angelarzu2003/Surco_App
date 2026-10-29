import dev.angel.sonora.buildlogic.libs
import dev.angel.sonora.buildlogic.versionString
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jlleitschuh.gradle.ktlint.KtlintExtension

/** ktlint en cada módulo: `gradlew ktlintCheck` revisa el estilo, `ktlintFormat` lo corrige. */
class QualityConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jlleitschuh.gradle.ktlint")
        extensions.configure<KtlintExtension> {
            version.set(libs.versionString("ktlint"))
            android.set(true)
            filter {
                exclude { it.file.path.contains("build${java.io.File.separator}generated") }
            }
        }
    }
}
