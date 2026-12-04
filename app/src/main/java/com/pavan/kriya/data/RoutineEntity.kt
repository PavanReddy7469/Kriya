package com.pavan.kriya.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val triggers: String,
    val stepsSerialized: String,
    val scheduleHour: Int? = null,
    val scheduleMinute: Int? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun stepList(): List<String> = stepsSerialized
        .split(STEP_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    fun triggerList(): List<String> = triggers
        .split(",")
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }

    companion object {
        const val STEP_SEPARATOR = "\n"

        fun serializeSteps(steps: List<String>): String =
            steps.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(STEP_SEPARATOR)
    }
}
