plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.compose)
}

android {
    namespace = "dev.angel.sonora.core.ui"
}

dependencies {
    api(project(":core:domain"))
    api(libs.coil.compose)
    // Portadas de los catálogos en línea (Coil 3 no trae red por defecto; se registra solo).
    implementation(libs.coil.network.okhttp)
    api(libs.backdrop)
    // Destinos con desvanecido barato (`screen`, ver ScreenTransitions.kt).
    implementation(libs.androidx.navigation.compose)
    testImplementation(project(":core:testing"))
}
