plugins {
    alias(libs.plugins.sonora.android.library)
}

android {
    namespace = "dev.angel.sonora.core.testing"
}

dependencies {
    api(project(":core:domain"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
}
