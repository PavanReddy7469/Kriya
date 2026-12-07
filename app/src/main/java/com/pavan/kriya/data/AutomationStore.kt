package com.pavan.kriya.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class TriggerType(val label: String) {
    TIME("Time / Schedule"),
    CHARGER_CONNECTED("Charger connected"),
    CHARGER_DISCONNECTED("Charger disconnected"),
    HEADSET_PLUGGED("Wired headset plugged"),
    HEADSET_UNPLUGGED("Wired headset unplugged"),
    BT_CONNECTED("Bluetooth connected"),
    BT_DISCONNECTED("Bluetooth disconnected"),
    APP_OPENED("App opened"),
    APP_CLOSED("App closed"),
    NOTIFICATION_MATCH("Notification received"),
    SCREEN_ON("Screen on / Boot")
}

@Entity(tableName = "automations")
data class AutomationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val triggerType: String,
    val triggerFilter: String = "", // device name, app name, or "app|sender|words" or "HH:mm"
    val condStartHour: Int? = null,
    val condEndHour: Int? = null,
    val condDaysCsv: String = "", // e.g. "2,3,4,5,6" (Calendar.MONDAY..FRIDAY)
    val condMinBattery: Int? = null,
    val condRequireHeadset: Boolean = false,
    val actionCommand: String,
    val enabled: Boolean = true,
    val runCount: Int = 0,
    val lastRunAtMs: Long = 0L
) {
    fun summaryLine(): String {
        val trig = TriggerType.entries.firstOrNull { it.name == triggerType }?.label ?: triggerType
        val filterPart = if (triggerFilter.isNotBlank()) " ($triggerFilter)" else ""
        val condParts = buildList {
            if (condStartHour != null && condEndHour != null) add("${condStartHour}h–${condEndHour}h")
            if (condMinBattery != null) add("battery ≥ ${condMinBattery}%")
            if (condRequireHeadset) add("headset")
        }
        val condStr = if (condParts.isNotEmpty()) " [if ${condParts.joinToString(", ")}]" else ""
        return "When $trig$filterPart$condStr → $actionCommand"
    }
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY id DESC")
    fun observeAll(): Flow<List<AutomationEntity>>

    @Query("SELECT * FROM automations WHERE enabled = 1")
    suspend fun getEnabled(): List<AutomationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AutomationEntity): Long

    @Update
    suspend fun update(entity: AutomationEntity)

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun deleteById(id: Long)
}

class AutomationRepository(private val context: Context) {

    private val dao by lazy { KriyaDatabase.getInstance(context).automationDao() }

    fun observeAll(): Flow<List<AutomationEntity>> = dao.observeAll()

    suspend fun getEnabled(): List<AutomationEntity> = dao.getEnabled()

    suspend fun save(entity: AutomationEntity): Long {
        return if (entity.id == 0L) {
            dao.insert(entity)
        } else {
            dao.update(entity)
            entity.id
        }
    }

    suspend fun duplicate(entity: AutomationEntity): Long {
        return dao.insert(entity.copy(id = 0L, name = "${entity.name} (copy)", runCount = 0, lastRunAtMs = 0L))
    }

    suspend fun delete(id: Long) = dao.deleteById(id)

    companion object {
        /**
         * Parses natural sentence into an AutomationEntity, e.g.:
         * "when I connect my earbuds, play my playlist"
         */
        fun parseSentence(sentence: String): AutomationEntity? {
            val clean = sentence.trim()
            val match = Regex("""^when\s+(.+?)[,;]\s*(.+)$""", RegexOption.IGNORE_CASE).matchEntire(clean)
                ?: return null
            val triggerPart = match.groupValues[1].trim().lowercase()
            val actionPart = match.groupValues[2].trim()
            if (actionPart.isEmpty()) return null

            val (type, filter) = when {
                triggerPart.contains("charger") && triggerPart.contains("disconnect") ->
                    TriggerType.CHARGER_DISCONNECTED to ""
                triggerPart.contains("charger") || triggerPart.contains("plug in power") ->
                    TriggerType.CHARGER_CONNECTED to ""
                triggerPart.contains("earbud") || triggerPart.contains("bluetooth") ->
                    TriggerType.BT_CONNECTED to ""
                triggerPart.contains("headset") || triggerPart.contains("earphone") ->
                    TriggerType.HEADSET_PLUGGED to ""
                triggerPart.contains("screen on") || triggerPart.contains("unlock") ->
                    TriggerType.SCREEN_ON to ""
                triggerPart.contains("open ") -> {
                    val app = triggerPart.substringAfter("open ").trim()
                    TriggerType.APP_OPENED to app
                }
                else -> TriggerType.TIME to "08:00"
            }

            return AutomationEntity(
                name = actionPart.take(28),
                triggerType = type.name,
                triggerFilter = filter,
                actionCommand = actionPart
            )
        }
    }
}
