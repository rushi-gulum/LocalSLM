package com.localslm.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class Conversation(
    @PrimaryKey val id: String,
    val title: String = "",
    val modelName: String,
    val createdAt: Long,
    val lastMessageAt: Long,
    val messageCount: Int
)
