package com.pavan.kriya.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.Calendar

@Entity(tableName = "task_patterns")
data class TaskPatternEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val normalizedTask: String,
    val displayCommand: String,
    val hourOfDay: Int,
    val dayOfWeek: Int,
    val triggerHint: String = "",
    val successCount: Int = 1,
    val dismissedUntilMs: Long = 0L,
    val neverSuggest: Boolean = false,
    val lastRunAtMs: Long = System.currentTimeMillis()
) {
    fun suggestionPrompt(): String {
        val timeBucket = when (hourOfDay) {
            in 5..11 -> "most mornings"
            in 12..16 -> "most afternoons"
            in 17..21 -> "most evenings"
            else -> "late at night"
        }
        return if (triggerHint.isNotBlank()) {
            "You run \"$displayCommand\" when $triggerHint. Make it an automation?"
        } else {
            "You run \"$displayCommand\" $timeBucket. Make it an automation?"
        }
    }
}

@Dao
interface TaskPatternDao {
    @Query("SELECT * FROM task_patterns WHERE normalizedTask = :normalized LIMIT 1")
    suspend fun findByNormalized(normalized: String): TaskPatternEntity?

    @Query("SELECT * FROM task_patterns WHERE neverSuggest = 0 AND successCount >= 3 ORDER BY successCount DESC, lastRunAtMs DESC")
    suspend fun getCandidates(): List<TaskPatternEntity>

    @Query("SELECT * FROM task_patterns ORDER BY lastRunAtMs DESC")
    fun observeAll(): Flow<List<TaskPatternEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TaskPatternEntity): Long

    @Query("UPDATE task_patterns SET dismissedUntilMs = :untilMs WHERE id = :id")
    suspend fun dismissUntil(id: Long, untilMs: Long)

    @Query("UPDATE task_patterns SET neverSuggest = 1 WHERE id = :id")
    suspend fun markNeverSuggest(id: Long)
}

class SuggestionRepository(private val context: Context) {
    private val dao = KriyaDatabase.getInstance(context).taskPatternDao()

    suspend fun recordSuccess(command: String, triggerHint: String = "") {
        val trimmed = command.trim()
        if (trimmed.length < 3) return
        val normalized = normalize(trimmed)
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val existing = dao.findByNormalized(normalized)
        val now = System.currentTimeMillis()
        if (existing == null) {
            dao.upsert(
                TaskPatternEntity(
                    normalizedTask = normalized,
                    displayCommand = trimmed,
                    hourOfDay = hour,
                    dayOfWeek = dow,
                    triggerHint = triggerHint,
                    successCount = 1,
                    lastRunAtMs = now
                )
            )
        } else {
            val similarTime = kotlin.math.abs(existing.hourOfDay - hour) <= 2 ||
                (triggerHint.isNotBlank() && triggerHint == existing.triggerHint)
            val nextCount = if (similarTime) existing.successCount + 1 else existing.successCount
            dao.upsert(
                existing.copy(
                    displayCommand = trimmed,
                    successCount = nextCount,
                    triggerHint = triggerHint.ifBlank { existing.triggerHint },
                    lastRunAtMs = now
                )
            )
        }
    }

    suspend fun getPendingSuggestion(): TaskPatternEntity? {
        if (!SettingsStore.isSuggestionsEnabled(context)) return null
        val today = currentDayKey()
        if (SettingsStore.getLastSuggestionShownDay(context) == today) return null
        val now = System.currentTimeMillis()
        val candidate = dao.getCandidates().firstOrNull { it.dismissedUntilMs <= now } ?: return null
        // Avoid suggesting if an automation with the same command already exists
        val existingAutos = AutomationRepository(context).getEnabled()
        if (existingAutos.any { it.actionCommand.equals(candidate.displayCommand, ignoreCase = true) }) {
            return null
        }
        return candidate
    }

    fun markShownToday() {
        SettingsStore.setLastSuggestionShownDay(context, currentDayKey())
    }

    suspend fun dismissForNow(id: Long) {
        val twoDaysMs = 2L * 24L * 60L * 60L * 1000L
        dao.dismissUntil(id, System.currentTimeMillis() + twoDaysMs)
        markShownToday()
    }

    suspend fun dismissForever(id: Long) {
        dao.markNeverSuggest(id)
        markShownToday()
    }

    suspend fun acceptSuggestion(pattern: TaskPatternEntity): AutomationEntity {
        val entity = if (pattern.triggerHint.isNotBlank()) {
            AutomationRepository.parseSentence("when ${pattern.triggerHint}, ${pattern.displayCommand}")
                ?: AutomationEntity(
                    name = pattern.displayCommand.take(36),
                    triggerType = TriggerType.TIME.name,
                    triggerFilter = String.format("%02d:00", pattern.hourOfDay),
                    actionCommand = pattern.displayCommand
                )
        } else {
            AutomationEntity(
                name = pattern.displayCommand.take(36),
                triggerType = TriggerType.TIME.name,
                triggerFilter = String.format("%02d:00", pattern.hourOfDay),
                condStartHour = (pattern.hourOfDay - 1).coerceAtLeast(0),
                condEndHour = (pattern.hourOfDay + 2).coerceAtMost(23),
                actionCommand = pattern.displayCommand
            )
        }
        val savedId = AutomationRepository(context).save(entity)
        dao.markNeverSuggest(pattern.id)
        markShownToday()
        StatsTracker.recordSuggestionAccepted(context)
        return entity.copy(id = savedId)
    }

    private fun currentDayKey(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    companion object {
        fun normalize(cmd: String): String =
            cmd.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}

object StatsTracker {
    fun recordHomeTask(context: Context, taps: Int = 1) {
        SettingsStore.recordHomeTaskStat(context, taps.coerceAtLeast(1))
    }

    fun recordBackgroundTask(context: Context) {
        SettingsStore.recordBackgroundTaskStat(context)
    }

    fun recordSuggestionAccepted(context: Context) {
        SettingsStore.incrementSuggestionsAccepted(context)
    }

    fun getAverageHomeTaps(context: Context): Double =
        SettingsStore.getAverageHomeTaps(context)

    fun getNoAppOpenPercent(context: Context): Int =
        SettingsStore.getNoAppOpenPercent(context)

    fun getSuggestionsAccepted(context: Context): Int =
        SettingsStore.getSuggestionsAccepted(context)
}
