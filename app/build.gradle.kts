import dev.angel.sonora.buildlogic.BundledNotes
import dev.angel.sonora.buildlogic.releaseSigning
import dev.angel.sonora.buildlogic.sonoraCertSha256
import dev.angel.sonora.buildlogic.sonoraHiddenSecret
import dev.angel.sonora.buildlogic.sonoraSecret

plugins {
    alias(libs.plugins.sonora.android.application)
    alias(libs.plugins.sonora.android.compose)
    alias(libs.plugins.sonora.android.hilt)
}

/** Campos de BuildConfig con claves de servicios y su nombre en `secrets.properties`. */
val secretFields = mapOf(
    "ACOUSTID_CLIENT_KEY" to "acoustIdClientKey",
    "JAMENDO_CLIENT_ID" to "jamendoClientId",
    "OWNED_FLAC_CATALOG_URL" to "ownedFlacCatalogUrl",
)

/** Las notas de una versión; las de prueba no tienen. */
fun notesOf(version: String?) = rootProject.file("docs/publicaciones/notas-$version.md").takeIf { it.isFile }

android {
    namespace = "dev.angel.sonora"

    defaultConfig {
        applicationId = "dev.angel.sonora"
        versionCode = 331
        versionName = "3.0.1"
        // Ajustes ofrece ver los cambios de esta versión solo si sus notas van dentro de la app.
        buildConfigField("boolean", "HAS_NOTES", "${notesOf(versionName) != null}")
        // Clave de aplicación de AcoustID ("Corregir etiquetas") desde secrets.properties (fuera de git).
        buildConfigField("String", "ACOUSTID_CLIENT_KEY", "\"${sonoraSecret("acoustIdClientKey")}\"")
        // Client ID de Jamendo (música Creative Commons), también desde secrets.properties.
        buildConfigField("String", "JAMENDO_CLIENT_ID", "\"${sonoraSecret("jamendoClientId")}\"")
        // URL pública del catálogo FLAC propio; vacía = usar el buscador FLAC integrado.
        buildConfigField("String", "OWNED_FLAC_CATALOG_URL", "\"${sonoraSecret("ownedFlacCatalogUrl")}\"")
    }

    compileOptions {
        // NewPipe Extractor (Plan A de YouTube) usa APIs de Java 11+ que Android 8 no trae completas.
        isCoreLibraryDesugaringEnabled = true
    }

    lint {
        // Revisa también todos los módulos de los que depende la app.
        checkDependencies = true
        abortOnError = true
    }

    buildFeatures {
        buildConfig = true
    }

    // Llave de producción: si existe keystore.properties (fuera de git), el release sale firmado y su huella se usa para
    // la verificación de firma y el bloqueo del motor (ver build-logic/ReleaseSigning.kt y ADR 0011).
    val release = releaseSigning()
    signingConfigs {
        if (release != null) {
            create("release") {
                storeFile = release.storeFile
                storePassword = release.storePassword
                keyAlias = release.keyAlias
                keyPassword = release.keyPassword
                // v2 + v3, con la misma llave y la misma huella. (v1/JAR no se puede: AGP la omite con minSdk â‰¥ 24.)
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "RELEASE_CERT_SHA256", "\"\"")
        }
        release {
            // Huella SHA-256 del certificado de producción (pública, no es un secreto): `-Psonora.certSha256=AB:CD:…`.
            // Si una copia modificada se vuelve a firmar con otra llave, la app lo detecta (ADR 0011).
            buildConfigField("String", "RELEASE_CERT_SHA256", "\"${sonoraCertSha256()}\"")
            // Las claves, escondidas con la huella de la firma (ADR 0041): no se leen a simple vista en el APK.
            secretFields.forEach { (field, key) -> buildConfigField("String", field, "\"${sonoraHiddenSecret(key, sonoraCertSha256())}\"") }
            signingConfig = signingConfigs.findByName("release")
            // R8 en modo completo (por defecto en AGP 8+): ofusca, elimina código muerto y los logs.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Igual que release pero firmada con la llave de depuración y "profileable": la usan Macrobenchmark y el
        // generador del Baseline Profile (módulo :baselineprofile). Sin huella esperada: no es la de producción.
        create("benchmark") {
            initWith(getByName("release"))
            // Otra app: con el mismo paquete y otra firma habría que desinstalar la estable (y perder sus datos).
            applicationIdSuffix = ".benchmark"
            buildConfigField("String", "RELEASE_CERT_SHA256", "\"\"")
            // Firmada con la llave de depuración: las claves van tal cual (escondidas con otra huella serían basura).
            secretFields.forEach { (field, key) -> buildConfigField("String", field, "\"${sonoraSecret(key)}\"") }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            proguardFile("benchmark-rules.pro")
        }
        // Versión experimental (rama experimental/ui): igual que release, pero otra app en el teléfono ("Surco Exp",
        // dev.angel.sonora.experimental) que se instala junto a la estable. Volver atrás = desinstalarla.
        create("experimental") {
            initWith(getByName("release"))
            applicationIdSuffix = ".experimental"
            versionNameSuffix = "-exp"
            matchingFallbacks += "release"
        }
    }
}

androidComponents {
    onVariants { variant ->
        val task = tasks.register<BundledNotes>("${variant.name}BundledNotes") {
            notesOf(android.defaultConfig.versionName)?.let(notes::set)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, BundledNotes::assets)
    }
}

dependencies {
    // Pruebas que usan clases de Android (p. ej. org.json al leer el Release de GitHub).
    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    // Instala el Baseline Profile (rutas precompiladas: arranque y desplazamiento más rápidos).
    implementation(libs.androidx.profileinstaller)
    implementation(project(":core:domain"))
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:security"))
    implementation(project(":engine:playback"))
    implementation(project(":engine:streaming"))
    // Plan A de YouTube (GPLv3). Quitar esta línea deja la cadena con los planes B, C y D.
    implementation(project(":engine:youtube"))
    implementation(project(":engine:audio-analysis"))
    implementation(project(":engine:recommender"))
    implementation(project(":feature:home"))
    implementation(project(":feature:library"))
    implementation(project(":feature:search"))
    implementation(project(":feature:playlists"))
    implementation(project(":feature:player"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:explore"))
    implementation(project(":feature:downloads"))
    implementation(project(":feature:video"))
    implementation(project(":feature:report"))
    implementation(project(":engine:video"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    // Versiones con los avisos de seguridad corregidos (OSV); llegan por NewPipe y Media3, que piden unas anteriores.
    constraints {
        implementation(libs.jsoup)
        implementation(libs.guava)
    }
}
