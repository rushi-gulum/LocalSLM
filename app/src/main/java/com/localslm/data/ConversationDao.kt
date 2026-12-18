package com.localslm.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): Conversation?
    @Query("SELECT * FROM conversations ORDER BY lastMessageAt DESC")
    suspend fun getAllConversations(): List<Conversation>

    @Query("SELECT * FROM conversations ORDER BY lastMessageAt DESC")
    fun getAllConversationsFlow(): Flow<List<Conversation>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: Conversation)

    @Delete
    suspend fun deleteConversation(conversation: Conversation)
}
