package com.pavan.kriya.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val appLabel: String,
    val appPackage: String,
    val intent: String = "",
    val pattern: String,
    val stepsScript: String,
    val createdAt: Long = System.currentTimeMillis()
)
