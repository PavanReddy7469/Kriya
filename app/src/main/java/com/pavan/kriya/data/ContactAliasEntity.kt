package com.pavan.kriya.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contact_aliases")
data class ContactAliasEntity(
    @PrimaryKey
    val nickname: String,
    val contactName: String,
    val phoneNumber: String,
    val createdAt: Long = System.currentTimeMillis()
)
