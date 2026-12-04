package com.pavan.kriya.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow

/**
 * Room-backed repository for user routines + starter routines.
 */
class RoutineRepository(context: Context) {

    private val dao = KriyaDatabase.getInstance(context).routineDao()

    fun observeAll(): Flow<List<RoutineEntity>> = dao.observeAll()

    suspend fun ensureStarterRoutines() {
        if (dao.getAll().isNotEmpty()) return
        val starters = listOf(
            RoutineEntity(
                name = "Good Morning",
                triggers = "good morning, run good morning",
                stepsSerialized = RoutineEntity.serializeSteps(
                    listOf("open YouTube", "wait 1000")
                )
            ),
            RoutineEntity(
                name = "Going to Sleep",
                triggers = "going to sleep, good night, sleep mode",
                stepsSerialized = RoutineEntity.serializeSteps(
                    listOf("set alarm 6:30 am", "open settings")
                )
            ),
            RoutineEntity(
                name = "Leaving Home",
                triggers = "leaving home, commute",
                stepsSerialized = RoutineEntity.serializeSteps(
                    listOf("open Maps")
                )
            )
        )
        starters.forEach { dao.insert(it) }
        Log.i(TAG, "Seeded ${starters.size} starter routines")
    }

    suspend fun createOrUpdateRoutine(
        name: String,
        steps: List<String>,
        triggers: String = name.trim().lowercase(),
        scheduleHour: Int? = null,
        scheduleMinute: Int? = null
    ): Long {
        val cleanName = name.trim()
        val existing = dao.getAll().firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        val entity = if (existing != null) {
            existing.copy(
                triggers = triggers.ifBlank { cleanName.lowercase() },
                stepsSerialized = RoutineEntity.serializeSteps(steps),
                scheduleHour = scheduleHour ?: existing.scheduleHour,
                scheduleMinute = scheduleMinute ?: existing.scheduleMinute
            )
        } else {
            RoutineEntity(
                name = cleanName,
                triggers = triggers.ifBlank { cleanName.lowercase() },
                stepsSerialized = RoutineEntity.serializeSteps(steps),
                scheduleHour = scheduleHour,
                scheduleMinute = scheduleMinute
            )
        }
        val id = dao.insert(entity)
        Log.i(TAG, "Saved routine \"$cleanName\" (${steps.size} steps)")
        return id
    }

    suspend fun updateRoutine(routine: RoutineEntity) {
        dao.update(routine)
    }

    suspend fun deleteRoutine(id: Long) {
        dao.deleteById(id)
    }

    suspend fun getById(id: Long): RoutineEntity? = dao.getById(id)

    suspend fun findByTrigger(input: String): RoutineEntity? {
        ensureStarterRoutines()
        val normalized = input.trim().lowercase()
            .removePrefix("run ")
            .removePrefix("start ")
            .trim()
        if (normalized.isEmpty()) return null

        return dao.getAll().firstOrNull { routine ->
            routine.name.equals(normalized, ignoreCase = true) ||
                routine.triggerList().any { it == normalized }
        }?.also {
            Log.i(TAG, "Matched routine: \"${it.name}\"")
        }
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
