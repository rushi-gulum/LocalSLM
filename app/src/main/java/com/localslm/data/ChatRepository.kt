package com.localslm.data

import kotlinx.coroutines.flow.Flow

class ChatRepository(
    private val messageDao: MessageDao,
    private val conversationDao: ConversationDao
) {
    fun getMessagesFlow(conversationId: String): Flow<List<ChatMessage>> =
        messageDao.getMessagesFlow(conversationId)

    suspend fun getMessages(conversationId: String): List<ChatMessage> =
        messageDao.getMessages(conversationId)

    suspend fun insertMessage(message: ChatMessage) {
        messageDao.insertMessage(message)
    }

    suspend fun clearConversation(conversationId: String) {
        messageDao.clearConversation(conversationId)
    }

    suspend fun getTotalTokens(conversationId: String): Int =
        messageDao.getTotalTokens(conversationId) ?: 0

    fun getConversationsFlow(): Flow<List<Conversation>> =
        conversationDao.getAllConversationsFlow()

    suspend fun getConversations(): List<Conversation> =
        conversationDao.getAllConversations()

    suspend fun createConversation(conversation: Conversation) {
        conversationDao.insertConversation(conversation)
    }

    suspend fun updateConversation(conversation: Conversation) {
        conversationDao.insertConversation(conversation)
    }

    suspend fun deleteConversation(conversation: Conversation) {
        conversationDao.deleteConversation(conversation)
        messageDao.clearConversation(conversation.id)
    }

    suspend fun updateMessageFeedback(messageId: Long, feedback: Int?) {
        messageDao.updateFeedback(messageId, feedback)
    }
}
