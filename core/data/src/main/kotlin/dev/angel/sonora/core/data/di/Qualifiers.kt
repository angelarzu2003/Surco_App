package dev.angel.sonora.core.data.di

import javax.inject.Qualifier

/** Scope que vive lo mismo que la app; para trabajo que no debe cancelarse al cerrar una pantalla. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher
