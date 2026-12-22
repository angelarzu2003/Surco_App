plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.compose)
    // Capturas de los componentes en los 4 temas: `gradlew :core:ui:recordRoborazziDebug` las guarda y
    // `verifyRoborazziDebug` falla si algo cambió de aspecto sin querer.
    alias(libs.plugins.roborazzi)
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
    // Color de la portada (DominantColor.kt).
    implementation(libs.androidx.palette)
    // Selector de carpetas del sistema y permiso de música (FolderAccess.kt).
    implementation(libs.androidx.activity.compose)
    // Destinos con desvanecido barato (`screen`, ver ScreenTransitions.kt).
    implementation(libs.androidx.navigation.compose)
    testImplementation(project(":core:testing"))
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}
