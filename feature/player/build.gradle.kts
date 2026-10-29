plugins {
    alias(libs.plugins.sonora.android.feature)
}

android {
    namespace = "dev.angel.sonora.feature.player"
}

dependencies {
    implementation(libs.androidx.palette)
    implementation(libs.reorderable)
    // Permiso del visualizador (se pide al encenderlo).
    implementation(libs.androidx.activity.compose)
}
