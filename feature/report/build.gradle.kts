plugins {
    alias(libs.plugins.sonora.android.feature)
}

android {
    namespace = "dev.angel.sonora.feature.report"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // Elegir la captura con el selector de fotos y "atrás" entre pasos.
    implementation(libs.androidx.activity.compose)
}
