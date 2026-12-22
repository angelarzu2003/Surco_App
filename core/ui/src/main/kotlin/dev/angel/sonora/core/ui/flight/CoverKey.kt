package dev.angel.sonora.core.ui.flight

/** De qué es una portada que viaja (ver [travellingCover]): igual en la lista y en la pantalla que abre. */
object CoverKey {
    fun playlist(id: Long) = "playlist/$id"

    fun album(id: Long) = "album/$id"

    fun artist(name: String) = "artist/$name"

    fun genre(name: String) = "genre/$name"

    /** Un álbum en línea, por su dirección. */
    fun online(url: String) = "online/$url"
}
