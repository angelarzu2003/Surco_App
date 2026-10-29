plugins {
    alias(libs.plugins.sonora.android.feature)
}

android {
    namespace = "dev.angel.sonora.feature.playlists"
}

dependencies {
    implementation(libs.reorderable)
    implementation(libs.androidx.activity.compose)
}
