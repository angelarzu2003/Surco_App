plugins {
    alias(libs.plugins.sonora.android.library)
    alias(libs.plugins.sonora.android.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "dev.angel.sonora.core.database"
    // MigrationTestHelper lee los esquemas exportados desde los assets de las pruebas.
    sourceSets {
        getByName("test") { assets.directories.add("$projectDir/schemas") }
    }
}

room {
    // Los esquemas exportados permiten probar migraciones y revisar cambios en cada pull request.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(libs.androidx.room.runtime)
    api(libs.androidx.room.ktx)
    api(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)
    implementation(project(":core:domain"))
    implementation(project(":core:security"))
    implementation(libs.sqlcipher.android)
    testImplementation(libs.androidx.room.testing)
}
