package com.pavan.kriya.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ContactAliasDao {

    @Query("SELECT * FROM contact_aliases ORDER BY createdAt DESC")
    suspend fun getAll(): List<ContactAliasEntity>

    @Query("SELECT * FROM contact_aliases WHERE nickname = :nickname LIMIT 1")
    suspend fun findByNickname(nickname: String): ContactAliasEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alias: ContactAliasEntity)

    @Query("DELETE FROM contact_aliases WHERE nickname = :nickname")
    suspend fun deleteByNickname(nickname: String)
}
