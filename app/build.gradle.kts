import dev.angel.sonora.buildlogic.releaseSigning
import dev.angel.sonora.buildlogic.sonoraCertSha256
import dev.angel.sonora.buildlogic.sonoraSecret

plugins {
    alias(libs.plugins.sonora.android.application)
    alias(libs.plugins.sonora.android.compose)
    alias(libs.plugins.sonora.android.hilt)
}

android {
    namespace = "dev.angel.sonora"

    defaultConfig {
        applicationId = "dev.angel.sonora"
        versionCode = 287
        versionName = "2.0.87"
        // Clave de aplicaciÃ³n de AcoustID ("Corregir etiquetas") desde secrets.properties (fuera de git).
        buildConfigField("String", "ACOUSTID_CLIENT_KEY", "\"${sonoraSecret("acoustIdClientKey")}\"")
        // API key de Last.fm (artistas similares), tambiÃ©n desde secrets.properties.
        buildConfigField("String", "LASTFM_API_KEY", "\"${sonoraSecret("lastFmApiKey")}\"")
        // Client ID de Jamendo (mÃºsica Creative Commons), tambiÃ©n desde secrets.properties.
        buildConfigField("String", "JAMENDO_CLIENT_ID", "\"${sonoraSecret("jamendoClientId")}\"")
        // URL pÃºblica del catÃ¡logo FLAC propio; vacÃ­a = usar el buscador FLAC integrado.
        buildConfigField("String", "OWNED_FLAC_CATALOG_URL", "\"${sonoraSecret("ownedFlacCatalogUrl")}\"")
    }

    compileOptions {
        // NewPipe Extractor (Plan A de YouTube) usa APIs de Java 11+ que Android 8 no trae completas.
        isCoreLibraryDesugaringEnabled = true
    }

    lint {
        // Revisa tambiÃ©n todos los mÃ³dulos de los que depende la app.
        checkDependencies = true
        abortOnError = true
    }

    buildFeatures {
        buildConfig = true
    }

    // Llave de producciÃ³n: si existe keystore.properties (fuera de git), el release sale firmado y su huella se usa para
    // la verificaciÃ³n de firma y el bloqueo del motor (ver build-logic/ReleaseSigning.kt y ADR 0011).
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
            // Huella SHA-256 del certificado de producciÃ³n (pÃºblica, no es un secreto): `-Psonora.certSha256=AB:CD:â€¦`.
            // Si una copia modificada se vuelve a firmar con otra llave, la app lo detecta (ADR 0011).
            buildConfigField("String", "RELEASE_CERT_SHA256", "\"${sonoraCertSha256()}\"")
            signingConfig = signingConfigs.findByName("release")
            // R8 en modo completo (por defecto en AGP 8+): ofusca, elimina cÃ³digo muerto y los logs.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Igual que release pero firmada con la llave de depuraciÃ³n y "profileable": la usan Macrobenchmark y el
        // generador del Baseline Profile (mÃ³dulo :baselineprofile). Sin huella esperada: no es la de producciÃ³n.
        create("benchmark") {
            initWith(getByName("release"))
            buildConfigField("String", "RELEASE_CERT_SHA256", "\"\"")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            proguardFile("benchmark-rules.pro")
        }
        // VersiÃ³n experimental (rama experimental/ui): igual que release, pero otra app en el telÃ©fono ("Surco Exp",
        // dev.angel.sonora.experimental) que se instala junto a la estable. Volver atrÃ¡s = desinstalarla.
        create("experimental") {
            initWith(getByName("release"))
            applicationIdSuffix = ".experimental"
            versionNameSuffix = "-exp"
            matchingFallbacks += "release"
        }
    }
}

dependencies {
    // Pruebas que usan clases de Android (p. ej. org.json al leer el Release de GitHub).
    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    // Instala el Baseline Profile (rutas precompiladas: arranque y desplazamiento mÃ¡s rÃ¡pidos).
    implementation(libs.androidx.profileinstaller)
    implementation(project(":core:domain"))
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:security"))
    implementation(project(":engine:playback"))
    implementation(project(":engine:streaming"))
    // Plan A de YouTube (GPLv3). Quitar esta lÃ­nea deja la cadena con los planes B, C y D.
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
