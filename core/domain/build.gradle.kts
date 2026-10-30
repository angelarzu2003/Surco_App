plugins {
    alias(libs.plugins.sonora.android.library)
}

android {
    namespace = "dev.angel.sonora.core.domain"
}

dependencies {
    // PagingData en el contrato de la biblioteca (listas muy grandes por partes).
    api(libs.androidx.paging.common)
}
