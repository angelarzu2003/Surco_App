package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface QuickAccessDao {
    @Query("SELECT * FROM quick_access_pins ORDER BY pinnedAt")
    fun observePins(): Flow<List<QuickAccessPinEntity>>

    @Upsert
    suspend fun pin(pin: QuickAccessPinEntity)

    @Query("DELETE FROM quick_access_pins WHERE `key` = :key")
    suspend fun unpin(key: String)
}
