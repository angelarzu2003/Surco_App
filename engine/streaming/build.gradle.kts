plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.angel.sonora.engine.streaming"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:security"))
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}

// Herramienta de desarrollo: ./gradlew :engine:streaming:testDebugUnitTest -Psonora.liveFlac=true (LiveFlacIntegrationTempTest).
tasks.withType<Test>().configureEach {
    providers.gradleProperty("sonora.liveFlac").orNull?.let { systemProperty("sonora.liveFlac", it) }
}
