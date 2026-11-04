package dev.angel.sonora.feature.video

import android.content.Context
import android.content.Intent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.engine.video.VideoScreenEntry
import javax.inject.Inject

/** La pantalla de video para el servicio de `:engine:video`: abrirla y saber si está en la ventana flotante. */
class ActivityVideoScreenEntry @Inject constructor() : VideoScreenEntry {
    override fun intent(context: Context): Intent = Intent(context, VideoActivity::class.java)

    override val isFloating: Boolean
        get() = VideoActivity.isFloating
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VideoScreenModule {
    @Binds
    abstract fun videoScreen(impl: ActivityVideoScreenEntry): VideoScreenEntry
}
