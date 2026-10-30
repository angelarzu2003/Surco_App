plugins {
    alias(libs.plugins.sonora.android.feature)
}

// Función oculta: ver videos de YouTube (Ajustes → Avanzado). Su propia pantalla (Activity) para la pantalla
// completa, el giro y la ventana flotante sin tocar la navegación de la app de música.
android {
    namespace = "dev.angel.sonora.feature.video"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    // Solo audio con la pantalla apagada: servicio con su notificación de reproducción.
    implementation(libs.androidx.media3.session)
    // Descargas de videos: trabajo de Android con notificación de progreso.
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.okhttp)
}
