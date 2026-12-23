plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora.core.security"
}

dependencies {
    api(libs.tink.android)
    implementation(project(":core:domain"))
    // Solo para comprobar la firma ML-DSA (SignedEnvelope): es Java puro y sirve en cualquier Android; Tink la pide al sistema.
    implementation(libs.bouncycastle)
    implementation(libs.kotlinx.serialization.json)
}
