package com.localslm

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localslm.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SettingsAndMigrationTest {
    private suspend fun restore(store: SettingsDataStore, value: AppSettings) {
        store.updateContextLength(value.contextLength); store.updateMaxTokens(value.maxTokens)
        store.updateMemoryWindowSize(value.memoryWindowSize); store.updateTemperature(value.temperature)
        store.updateTopP(value.topP); store.updateRepeatPenalty(value.repeatPenalty)
        store.updateSystemInstruction(value.systemInstruction); store.updateSelectedModelId(value.selectedModelId)
        store.updateStreamingEnabled(value.streamingEnabled); store.updateMemoryEnabled(value.memoryEnabled)
        store.updateRulesEnabled(value.rulesEnabled); store.updateKvCacheEnabled(value.kvCacheEnabled)
        store.updateResponseCacheEnabled(value.responseCacheEnabled); store.updateStopRepetition(value.stopRepetition)
        store.updateInferenceTimeout(value.inferenceTimeoutSeconds)
    }
    @Test fun everySettingPersistsAndRelatedLimitsStayConsistent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val original = store.settings.first()
        try {
            val desired = AppSettings(maxTokens = 128, temperature = 0f, topP = 0.75f, repeatPenalty = 1.4f,
                contextLength = 1024, systemInstruction = "नमस्ते 😀", memoryWindowSize = 512,
                streamingEnabled = false, memoryEnabled = false, selectedModelId = "test-selected",
                rulesEnabled = false, responseCacheEnabled = false, kvCacheEnabled = false,
                stopRepetition = false, inferenceTimeoutSeconds = 25)
            restore(store, desired)
            assertEquals(desired, SettingsDataStore(context).settings.first())
            store.updateContextLength(512); store.updateMaxTokens(4096); store.updateMemoryWindowSize(8192)
            val resized = store.settings.first()
            assertEquals(447, resized.maxTokens)
            assertEquals(64, resized.memoryWindowSize)
            assertTrue(resized.maxTokens + resized.memoryWindowSize < resized.contextLength)
            store.updateTopP(0f)
            assertEquals(0.01f, store.settings.first().topP)
        } finally { restore(store, original) }
    }

    @Test fun removingFeedbackPreservesExistingChatsAndMessageIds() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "feedback-migration-${UUID.randomUUID()}.db"
        val legacy = FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name).callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, timestamp INTEGER NOT NULL, tokenCount INTEGER NOT NULL, feedback INTEGER)")
                    db.execSQL("CREATE TABLE conversations (id TEXT NOT NULL, title TEXT NOT NULL, modelName TEXT NOT NULL, createdAt INTEGER NOT NULL, lastMessageAt INTEGER NOT NULL, messageCount INTEGER NOT NULL, PRIMARY KEY(id))")
                    db.execSQL("INSERT INTO conversations VALUES ('test','Existing chat','model',1,2,2)")
                    db.execSQL("INSERT INTO messages VALUES (41,'test','USER','Hello',1,1,NULL)")
                    db.execSQL("INSERT INTO messages VALUES (42,'test','ASSISTANT','नमस्ते 😀',2,2,1)")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
            }).build())
        legacy.writableDatabase
        legacy.close()
        val upgraded = Room.databaseBuilder(context, ChatDatabase::class.java, name)
            .addMigrations(ChatDatabase.MIGRATION_3_4).build()
        try {
            val messages = upgraded.messageDao().getMessages("test")
            assertEquals(listOf(41L, 42L), messages.map { it.id })
            assertEquals("नमस्ते 😀", messages.last().content)
            assertEquals("Existing chat", upgraded.conversationDao().getConversation("test")!!.title)
            upgraded.openHelper.readableDatabase.query("PRAGMA table_info(messages)").use { cursor ->
                val column = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) assertNotEquals("feedback", cursor.getString(column))
            }
        } finally { upgraded.close(); context.deleteDatabase(name) }
    }
}
