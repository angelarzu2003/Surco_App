plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.angel.sonora.engine.recommender"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(project(":core:domain"))
    implementation(libs.litert)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(project(":core:testing"))
}
