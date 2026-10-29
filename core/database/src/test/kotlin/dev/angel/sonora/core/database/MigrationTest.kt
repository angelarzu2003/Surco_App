package dev.angel.sonora.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Actualizar la app no debe perder la biblioteca, las listas ni el historial. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SonoraDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    /** La ruta completa: con solo el nombre, Room no reconoce la base que crea el ayudante en Robolectric. */
    private val path: String
        get() = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath(DB).absolutePath

    @Test
    fun `v1 to latest keeps every row and adds the streaming, lyrics and recommender tables`() {
        helper.createDatabase(path, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO tracks (id, source, sourceId, uri, title, artist, album, albumId, durationMs, trackNumber, year,
                    genre, folder, mimeType, bitrateKbps, sampleRateHz, bitDepth, sizeBytes, artworkUri, dateAdded)
                VALUES (1, 'local', '42', 'content://media/external/audio/media/42', 'Luz de neón', 'Faros', 'Faros', 7,
                    200000, 1, 2024, 'Rock', 'Music/', 'audio/flac', 900, 96000, 24, 1000, NULL, 0)
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO playlists (id, name, description, coverUri, createdAt, updatedAt) VALUES (1, 'Favoritas', '', NULL, 0, 0)",
            )
            db.execSQL("INSERT INTO playlist_tracks (entryId, playlistId, trackId, position, addedAt) VALUES (1, 1, 1, 1.0, 0)")
            db.execSQL("INSERT INTO feedback (trackId, type, at) VALUES (1, 'LIKE', 0)")
        }

        helper.runMigrationsAndValidate(path, LATEST, true).use { db ->
            fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                it.getInt(0)
            }
            assertEquals(1, count("tracks"))
            assertEquals(1, count("playlist_tracks"))
            assertEquals(1, count("feedback"))
            assertEquals(0, count("downloads"))
            assertEquals(0, count("provider_events"))
            assertEquals(0, count("lyrics"))
            for (table in listOf(
                "track_features",
                "analysis_failures",
                "taste_clusters",
                "taste_seeds",
                "bandit_arms",
                "served_recommendations",
            )) {
                assertEquals(0, count(table))
            }
            // El índice de búsqueda sigue funcionando sin acentos.
            db.query("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'neon'").use { assertEquals(1, it.count) }
        }
    }

    private companion object {
        const val DB = "migration-test.db"
        const val LATEST = 5
    }
}
