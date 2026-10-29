plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora.engine.recommender"
}

dependencies {
    implementation(project(":core:domain"))

    testImplementation(project(":core:testing"))
}
