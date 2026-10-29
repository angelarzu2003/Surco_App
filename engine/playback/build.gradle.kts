plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora.engine.playback"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:security"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)
    // Letras incrustadas en los archivos (MetadataRetriever).
    implementation(libs.androidx.media3.inspector)

    testImplementation(project(":core:testing"))
}
