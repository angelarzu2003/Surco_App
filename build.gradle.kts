// Los plugins se declaran aquí (sin aplicar) para que todos los módulos usen la misma versión.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.detekt)
}

// Detekt sobre todo el código con una sola configuración (config/detekt/detekt.yml).
detekt {
    buildUponDefaultConfig.set(true)
    parallel.set(true)
    config.setFrom(files("config/detekt/detekt.yml"))
    // Avisos aceptados del buscador FLAC (solo estilo: números sin nombre, funciones largas). Lo nuevo sí se marca.
    baseline.set(file("config/detekt/detekt-baseline.xml"))
    source.setFrom(
        fileTree(rootDir) {
            include("**/src/main/kotlin/**/*.kt", "build-logic/convention/src/main/kotlin/**/*.kt")
            exclude("**/build/**")
        },
    )
}
