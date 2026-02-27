package com.localslm.ui.navigation

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.localslm.LocalSLMApplication
import com.localslm.data.ChatExporter
import com.localslm.ui.*
import java.io.File

object Routes {
    const val CHAT = "chat"
    const val MODELS = "models"
    const val SETTINGS = "settings"
}

@Composable
fun AppNavigation(navController: NavHostController) {
    val context = LocalContext.current
    val app = context.applicationContext as LocalSLMApplication

    val chatViewModel: ChatViewModel = viewModel(
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return ChatViewModel(
                    chatRepository = app.chatRepository,
                    llmEngine = app.llmEngine,
                    settingsDataStore = app.settingsDataStore,
                    modelManager = app.modelManager,
                    fileManager = app.fileManager
                ) as T
            }
        }
    )

    NavHost(navController = navController, startDestination = Routes.CHAT) {
        composable(Routes.CHAT) {
            val exporter = remember { ChatExporter(context) }
            ChatScreen(
                viewModel = chatViewModel,
                onNavigateToModels = { navController.navigate(Routes.MODELS) },
                onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                onExportChat = { format ->
                    val messages = chatViewModel.messages.value
                    if (messages.isNotEmpty()) {
                        val modelName = chatViewModel.uiState.value.loadedModelName
                        val file: File? = when (format) {
                            ExportFormat.TXT -> exporter.exportToTxt(messages, modelName)
                            ExportFormat.JSON -> exporter.exportToJson(messages, modelName)
                            ExportFormat.PDF -> exporter.exportToPdf(messages, modelName)
                        }
                        val mimeType = when (format) {
                            ExportFormat.TXT -> "text/plain"
                            ExportFormat.JSON -> "application/json"
                            ExportFormat.PDF -> "application/pdf"
                        }
                        if (file != null) {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Export Chat"))
                        }
                    }
                }
            )
        }

        composable(Routes.MODELS) {
            val modelDownloadViewModel: ModelDownloadViewModel = viewModel(
                factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return ModelDownloadViewModel(
                            modelManager = app.modelManager,
                            settingsDataStore = app.settingsDataStore
                        ) as T
                    }
                }
            )
            ModelDownloadScreen(
                viewModel = modelDownloadViewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                        return SettingsViewModel(
                            settingsDataStore = app.settingsDataStore
                        ) as T
                    }
                }
            )
            SettingsScreen(
                viewModel = settingsViewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
