plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

// Plan A de YouTube, aislado: NewPipe Extractor es GPLv3 y se rompe cuando YouTube cambia su web.
// Quitar este módulo de :app deja la cadena funcionando con los planes B, C y D (ver ADR 0007).
android {
    namespace = "dev.angel.sonora.engine.youtube"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        // NewPipe usa APIs de Java 11+ (java.nio.file, etc.) que Android 8 no trae completas.
        isCoreLibraryDesugaringEnabled = true
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":engine:streaming"))
    implementation(libs.newpipe.extractor)
    // JsonObject de las respuestas de YouTube (NewPipe lo trae solo para su uso interno).
    implementation(libs.newpipe.nanojson)
    // Listas de Spotify desde su enlace (la página trae los datos en JSON).
    implementation(libs.kotlinx.serialization.json)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}

// Herramienta de desarrollo: ./gradlew :engine:youtube:testDebugUnitTest -Psonora.liveSongs=<lista> (LiveSongRecognitionTest).
tasks.withType<Test>().configureEach {
    providers.gradleProperty("sonora.liveSongs").orNull?.let { systemProperty("sonora.liveSongs", it) }
    providers.gradleProperty("sonora.liveStream").orNull?.let { systemProperty("sonora.liveStream", it) }
    providers.gradleProperty("sonora.liveWarmup").orNull?.let { systemProperty("sonora.liveWarmup", it) }
    providers.gradleProperty("sonora.liveVideos").orNull?.let { systemProperty("sonora.liveVideos", it) }
}
