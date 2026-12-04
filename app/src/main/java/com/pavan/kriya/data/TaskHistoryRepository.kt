package com.pavan.kriya.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

class TaskHistoryRepository(context: Context) {

    private val dao = KriyaDatabase.getInstance(context).taskHistoryDao()

    fun observeRecent(): Flow<List<TaskHistoryEntity>> = dao.observeRecent()

    suspend fun record(
        taskText: String,
        planScript: String,
        outcome: String,
        timeTakenMs: Long
    ) {
        dao.insert(
            TaskHistoryEntity(
                taskText = taskText,
                planScript = planScript,
                outcome = outcome,
                timeTakenMs = timeTakenMs
            )
        )
        dao.trimTo50()
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
