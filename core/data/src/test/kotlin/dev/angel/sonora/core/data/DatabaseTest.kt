package dev.angel.sonora.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.angel.sonora.core.data.history.RoomPlaybackHistoryRepository
import dev.angel.sonora.core.data.library.LocalTrackSync
import dev.angel.sonora.core.data.library.RoomLibraryRepository
import dev.angel.sonora.core.data.playlist.RoomPlaylistRepository
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.testing.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Before

/** Base para pruebas con una base de datos Room real en memoria (sin cifrar). */
abstract class DatabaseTest {

    protected lateinit var db: SonoraDatabase
    protected lateinit var sync: LocalTrackSync
    protected lateinit var library: RoomLibraryRepository
    protected lateinit var playlists: RoomPlaylistRepository
    protected lateinit var history: RoomPlaybackHistoryRepository

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SonoraDatabase::class.java).build()
        sync = LocalTrackSync(db, db.trackDao())
        library = RoomLibraryRepository(db.trackDao(), db.playlistDao(), db.signalDao(), LibraryConfig(), Dispatchers.IO)
        playlists = RoomPlaylistRepository(db, db.playlistDao(), db.trackDao(), Dispatchers.IO)
        history = RoomPlaybackHistoryRepository(db.signalDao(), FakeSettingsRepository(), Dispatchers.IO)
    }

    @After
    fun closeDatabase() = db.close()

    protected fun entity(
        sourceId: String,
        title: String = "Canción $sourceId",
        artist: String = "Artista",
        album: String = "Álbum",
        albumId: Long? = 1,
        trackNumber: Int? = null,
        folder: String? = "Music/",
        dateAdded: Long = 0,
    ) = TrackEntity(
        source = "local",
        sourceId = sourceId,
        uri = "content://media/external/audio/media/$sourceId",
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = 200_000,
        trackNumber = trackNumber,
        year = 2024,
        genre = "Rock",
        folder = folder,
        mimeType = "audio/flac",
        bitrateKbps = 900,
        sampleRateHz = 44_100,
        bitDepth = 16,
        sizeBytes = 10_000_000,
        artworkUri = null,
        dateAdded = dateAdded,
    )

    /** Inserta canciones como lo haría un escaneo y las devuelve como modelos de dominio. */
    protected suspend fun seed(vararg entities: TrackEntity): List<Track> {
        sync.replace(entities.toList())
        val all = library.observeTracks(TrackFilter.All).first()
        return entities.map { e -> all.first { it.uri == e.uri } }
    }
}
