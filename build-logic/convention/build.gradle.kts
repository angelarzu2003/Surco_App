plugins {
    `kotlin-dsl`
}

group = "dev.angel.sonora.buildlogic"

dependencies {
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.ktlint.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = libs.plugins.sonora.android.application.get().pluginId
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = libs.plugins.sonora.android.library.get().pluginId
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = libs.plugins.sonora.android.compose.get().pluginId
            implementationClass = "AndroidComposeConventionPlugin"
        }
        register("androidHilt") {
            id = libs.plugins.sonora.android.hilt.get().pluginId
            implementationClass = "AndroidHiltConventionPlugin"
        }
        register("quality") {
            id = "sonora.quality"
            implementationClass = "QualityConventionPlugin"
        }
        register("androidRust") {
            id = libs.plugins.sonora.android.rust.get().pluginId
            implementationClass = "RustConventionPlugin"
        }
        register("androidFeature") {
            id = libs.plugins.sonora.android.feature.get().pluginId
            implementationClass = "AndroidFeatureConventionPlugin"
        }
    }
}
