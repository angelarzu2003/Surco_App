package dev.angel.sonora.crash

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.repository.CrashLog
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [CrashLog] sobre el archivo que guarda [CrashReports] al cerrarse la app. */
class AppCrashLog @Inject constructor(@ApplicationContext private val context: Context) : CrashLog {
    override suspend fun pending(): String? = withContext(Dispatchers.IO) { CrashReports.pending(context) }

    override fun discard() = CrashReports.discard(context)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CrashModule {
    /** "Reportar un problema" manda el último cierre a soporte junto con lo que se llenó. */
    @Binds
    abstract fun bindCrashLog(impl: AppCrashLog): CrashLog
}
