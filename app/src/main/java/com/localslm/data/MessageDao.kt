package com.localslm.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :convId ORDER BY timestamp ASC")
    suspend fun getMessages(convId: String): List<ChatMessage>

    @Query("SELECT * FROM messages WHERE conversationId = :convId ORDER BY timestamp ASC")
    fun getMessagesFlow(convId: String): Flow<List<ChatMessage>>

    @Insert
    suspend fun insertMessage(message: ChatMessage)

    @Query("DELETE FROM messages WHERE conversationId = :convId")
    suspend fun clearConversation(convId: String)

    @Query("SELECT SUM(tokenCount) FROM messages WHERE conversationId = :convId")
    suspend fun getTotalTokens(convId: String): Int?

    @Query("UPDATE messages SET feedback = :feedback WHERE id = :messageId")
    suspend fun updateFeedback(messageId: Long, feedback: Int?)
}
