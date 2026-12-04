package com.pavan.kriya.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoryDao {

    @Query("SELECT * FROM memory_favorites ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM memory_favorites ORDER BY updatedAt DESC")
    suspend fun getAllFavorites(): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM memory_favorites WHERE key = :key")
    suspend fun deleteFavorite(key: String)

    @Query("DELETE FROM memory_favorites")
    suspend fun clearFavorites()

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    fun observeFacts(): Flow<List<FactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    suspend fun getAllFacts(): List<FactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(fact: FactEntity): Long

    @Query("UPDATE memory_facts SET factText = :text WHERE id = :id")
    suspend fun updateFact(id: Long, text: String)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteFact(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun clearFacts()

    @Query("SELECT * FROM contact_aliases ORDER BY createdAt DESC")
    fun observeAliases(): Flow<List<ContactAliasEntity>>

    @Query("DELETE FROM contact_aliases")
    suspend fun clearAliases()
}
