plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

// Motor de la función de videos: reproductor compartido, fuentes y calidades, servicio en segundo plano y descargas.
// Las pantallas están en :feature:video.
android {
    namespace = "dev.angel.sonora.engine.video"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    // Solo audio con la pantalla apagada: servicio con su notificación de reproducción.
    implementation(libs.androidx.media3.session)
    // Descargas de videos: trabajo de Android con notificación de progreso.
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.okhttp)

    testImplementation(project(":core:testing"))
}
