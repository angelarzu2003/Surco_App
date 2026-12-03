package dev.angel.sonora.feature.settings

/** Una pieza de terceros que Sonora usa y su licencia. */
internal data class OpenSourceItem(val name: String, val license: String, val url: String)

/** Lo principal que va dentro del APK (y los servicios de datos que consulta). Las versiones viven en libs.versions.toml. */
internal val OPEN_SOURCE = listOf(
    OpenSourceItem("NewPipe Extractor", "GPL-3.0", "github.com/TeamNewPipe/NewPipeExtractor"),
    OpenSourceItem("AndroidX y Jetpack Compose", "Apache-2.0", "developer.android.com/jetpack"),
    OpenSourceItem("Media3 (ExoPlayer)", "Apache-2.0", "github.com/androidx/media"),
    OpenSourceItem("Room y WorkManager", "Apache-2.0", "developer.android.com/jetpack"),
    OpenSourceItem("Dagger / Hilt", "Apache-2.0", "dagger.dev"),
    OpenSourceItem("Kotlin, corrutinas y kotlinx.serialization", "Apache-2.0", "kotlinlang.org"),
    OpenSourceItem("OkHttp", "Apache-2.0", "square.github.io/okhttp"),
    OpenSourceItem("TIDAL SDK for Android", "Apache-2.0", "github.com/tidal-music/tidal-sdk-android"),
    OpenSourceItem("Coil", "Apache-2.0", "coil-kt.github.io/coil"),
    OpenSourceItem("Tink", "Apache-2.0", "developers.google.com/tink"),
    OpenSourceItem("SQLCipher for Android", "BSD-3-Clause", "zetetic.net/sqlcipher"),
    OpenSourceItem("Reorderable", "Apache-2.0", "github.com/Calvin-LL/Reorderable"),
    OpenSourceItem("Backdrop (vidrio líquido)", "Apache-2.0", "github.com/Kyant0/AndroidLiquidGlass"),
    OpenSourceItem("JNA", "Apache-2.0 / LGPL-2.1", "github.com/java-native-access/jna"),
    OpenSourceItem("UniFFI", "MPL-2.0", "github.com/mozilla/uniffi-rs"),
    OpenSourceItem("Symphonia", "MPL-2.0", "github.com/pdeljanov/Symphonia"),
    OpenSourceItem("RustFFT / RealFFT", "MIT / Apache-2.0", "github.com/HEnquist/realfft"),
    OpenSourceItem("Datos: MusicBrainz y ListenBrainz", "CC0", "metabrainz.org"),
    OpenSourceItem("Letras: LRCLIB", "Datos abiertos", "lrclib.net"),
    OpenSourceItem("Letras: LyricsPlus", "Servicio de la comunidad", "github.com/ibratabian17/lyricsplus"),
    OpenSourceItem("Catálogos: Audius, Jamendo e Internet Archive", "Términos de cada API", "audius.co · jamendo.com · archive.org"),
)
