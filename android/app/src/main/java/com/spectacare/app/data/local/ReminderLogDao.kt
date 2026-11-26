package com.spectacare.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderLogDao {

    @Query("SELECT * FROM reminder_logs ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 25): Flow<List<ReminderLogEntity>>

    @Insert
    suspend fun insert(log: ReminderLogEntity)

    @Query("DELETE FROM reminder_logs")
    suspend fun clearAll()
}
