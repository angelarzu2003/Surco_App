plugins {
    alias(libs.plugins.sonora.android.rust)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora.engine.audio"
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(project(":core:domain"))
    implementation(project(":core:security"))
    // UniFFI llama a Rust con JNA: en Android el AAR trae libjnidispatch por ABI; en la JVM, el JAR.
    implementation(libs.jna) { artifact { type = "aar" } }
    implementation(libs.androidx.work.runtime)
    // Muestras de canciones en línea: el mismo cliente (y su política de red) que el streaming.
    implementation(libs.okhttp)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.jna)
    testImplementation(project(":core:testing"))
}
