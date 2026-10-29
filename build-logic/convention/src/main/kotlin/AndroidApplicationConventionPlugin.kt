import com.android.build.api.dsl.ApplicationExtension
import dev.angel.sonora.buildlogic.configureAndroid
import dev.angel.sonora.buildlogic.libs
import dev.angel.sonora.buildlogic.versionInt
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("sonora.quality")
        extensions.configure<ApplicationExtension> {
            configureAndroid(this)
            defaultConfig.targetSdk = libs.versionInt("targetSdk")
        }
    }
}
