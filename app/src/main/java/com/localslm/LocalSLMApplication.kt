package com.localslm

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.room.Room
import androidx.work.WorkManager
import com.localslm.data.ChatDatabase
import com.localslm.data.ChatRepository
import com.localslm.data.FileManager
import com.localslm.data.ModelManager
import com.localslm.data.SettingsDataStore

class LocalSLMApplication : Application() {

    val database: ChatDatabase by lazy {
        Room.databaseBuilder(this, ChatDatabase::class.java, "localslm_db")
            .addMigrations(ChatDatabase.MIGRATION_1_2, ChatDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()
    }

    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }
    val fileManager: FileManager by lazy { FileManager(this) }
    val modelManager: ModelManager by lazy {
        ModelManager(this, WorkManager.getInstance(this), fileManager)
    }
    val llmEngine: LLMEngine get() = LLMEngine.instance
    val chatRepository: ChatRepository by lazy {
        ChatRepository(database.messageDao(), database.conversationDao())
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val channel = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            "Model Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress notifications for model downloads"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "model_download"
    }
}
