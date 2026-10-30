plugins {
    alias(libs.plugins.sonora.android.feature)
}

android {
    namespace = "dev.angel.sonora.feature.library"
}

dependencies {
    // Selector de archivos del sistema para importar listas.
    implementation(libs.androidx.activity.compose)
    // "Me gusta": mover canciones manteniéndolas pulsadas.
    implementation(libs.reorderable)
    // Canciones por partes: con miles, la lista no se carga entera.
    implementation(libs.androidx.paging.compose)
}
