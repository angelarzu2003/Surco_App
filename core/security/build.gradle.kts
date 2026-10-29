plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora.core.security"
}

dependencies {
    api(libs.tink.android)
    implementation(project(":core:domain"))
}
