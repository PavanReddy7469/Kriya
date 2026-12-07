package com.pavan.kriya.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SkillEntity::class,
        TaskHistoryEntity::class,
        ContactAliasEntity::class,
        FavoriteEntity::class,
        FactEntity::class,
        RoutineEntity::class,
        SafetyLogEntity::class,
        AutomationEntity::class,
        TaskPatternEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class KriyaDatabase : RoomDatabase() {

    abstract fun skillDao(): SkillDao
    abstract fun taskHistoryDao(): TaskHistoryDao
    abstract fun contactAliasDao(): ContactAliasDao
    abstract fun memoryDao(): MemoryDao
    abstract fun routineDao(): RoutineDao
    abstract fun safetyLogDao(): SafetyLogDao
    abstract fun automationDao(): AutomationDao
    abstract fun taskPatternDao(): TaskPatternDao

    companion object {
        @Volatile
        private var instance: KriyaDatabase? = null

        fun getInstance(context: Context): KriyaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KriyaDatabase::class.java,
                    "kriya.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
