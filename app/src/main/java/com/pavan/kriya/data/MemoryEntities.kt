package com.pavan.kriya.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memory_favorites")
data class FavoriteEntity(
    @PrimaryKey
    val key: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class FactEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val factText: String,
    val createdAt: Long = System.currentTimeMillis()
)
