package dev.angel.sonora.engine.recommender

import javax.inject.Qualifier

/** Trabajo del recomendador que sobrevive a la pantalla que lo pidió (actualizar Inicio en segundo plano). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class RecommenderScope
