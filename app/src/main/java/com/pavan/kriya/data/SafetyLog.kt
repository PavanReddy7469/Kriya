package com.pavan.kriya.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Entity(tableName = "safety_log")
data class SafetyLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long = System.currentTimeMillis(),
    val taskText: String,
    val appName: String,
    val stepsCount: Int,
    val riskTier: String,
    val outcome: String
)

@Dao
interface SafetyLogDao {
    @Query("SELECT * FROM safety_log ORDER BY timestampMs DESC LIMIT 200")
    fun observeAll(): Flow<List<SafetyLogEntity>>

    @Query("SELECT * FROM safety_log ORDER BY timestampMs DESC LIMIT 200")
    suspend fun getAll(): List<SafetyLogEntity>

    @Insert
    suspend fun insert(entry: SafetyLogEntity)

    @Query("DELETE FROM safety_log")
    suspend fun clearAll()
}

/**
 * Persists safety audit entries without storing typed sensitive text or message contents.
 */
class SafetyLogRepository(private val context: Context) {

    private val dao by lazy { KriyaDatabase.getInstance(context).safetyLogDao() }

    fun observeAll(): Flow<List<SafetyLogEntity>> = dao.observeAll()

    suspend fun record(
        taskText: String,
        appName: String,
        stepsCount: Int,
        riskTier: String,
        outcome: String
    ) {
        val redactedTask = redactSensitiveTaskText(taskText)
        dao.insert(
            SafetyLogEntity(
                timestampMs = System.currentTimeMillis(),
                taskText = redactedTask,
                appName = appName.ifBlank { "-" },
                stepsCount = stepsCount,
                riskTier = riskTier,
                outcome = outcome
            )
        )
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    suspend fun exportToTextFile(): File {
        val entries = dao.getAll()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("Kriya Safety Log Export (${fmt.format(Date())})")
        sb.appendLine("=".repeat(50))
        entries.forEach { e ->
            sb.appendLine("[${fmt.format(Date(e.timestampMs))}] risk=${e.riskTier} | app=${e.appName} | steps=${e.stepsCount} | outcome=${e.outcome}")
            sb.appendLine("  task: ${e.taskText}")
        }
        val dir = context.getExternalFilesDir("safety_logs") ?: File(context.filesDir, "safety_logs")
        if (!dir.exists()) dir.mkdirs()
        val outFile = File(dir, "kriya_safety_log_${System.currentTimeMillis()}.txt")
        outFile.writeText(sb.toString())
        return outFile
    }

    private fun redactSensitiveTaskText(raw: String): String {
        val lower = raw.lowercase()
        return if (lower.startsWith("reply ") || lower.startsWith("tell ") ||
            lower.contains("whatsapp") || lower.startsWith("sms ")
        ) {
            raw.take(36) + " [content redacted]"
        } else {
            raw.take(120)
        }
    }
}
