package com.pavan.kriya.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskHistoryDao {

    @Query("SELECT * FROM task_history ORDER BY createdAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<TaskHistoryEntity>>

    @Insert
    suspend fun insert(entry: TaskHistoryEntity): Long

    @Query(
        "DELETE FROM task_history WHERE id NOT IN (SELECT id FROM task_history ORDER BY createdAt DESC LIMIT 50)"
    )
    suspend fun trimTo50()

    @Query("DELETE FROM task_history")
    suspend fun clearAll()
}
