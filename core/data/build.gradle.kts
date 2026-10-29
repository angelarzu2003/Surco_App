plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.angel.sonora.core.data"
}

dependencies {
    api(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:security"))
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    // "Buscar carátulas" como trabajo de Android en segundo plano (sobrevive a cerrar la app).
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(project(":core:testing"))
}
