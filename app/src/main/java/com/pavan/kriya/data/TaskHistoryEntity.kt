package com.pavan.kriya.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "task_history")
data class TaskHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskText: String,
    val planScript: String,
    val outcome: String,
    val timeTakenMs: Long,
    val createdAt: Long = System.currentTimeMillis()
)
