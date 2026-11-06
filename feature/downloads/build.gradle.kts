plugins {
    alias(libs.plugins.sonora.android.feature)
}

android {
    namespace = "dev.angel.sonora.feature.downloads"
}

dependencies {
    // "Atrás" sale de la selección de varias descargas.
    implementation(libs.androidx.activity.compose)
}
