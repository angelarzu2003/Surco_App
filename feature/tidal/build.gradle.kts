plugins {
    alias(libs.plugins.sonora.android.feature)
    alias(libs.plugins.kotlin.serialization)
}

// "Tu suscripción de TIDAL": todo pasa por el SDK oficial, en su propia pantalla. No toca la búsqueda, la cola ni las
// descargas de Surco; tampoco guarda música.
android {
    namespace = "dev.angel.sonora.feature.tidal"
}

dependencies {
    implementation(libs.tidal.auth)
    implementation(libs.tidal.player)
    implementation(libs.tidal.eventproducer)
    // El SDK pide un Media3 más viejo: aquí también se usa (y se prueba) el de Surco.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.activity.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
}
