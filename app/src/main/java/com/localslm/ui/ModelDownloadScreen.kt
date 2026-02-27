package com.localslm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.localslm.data.DownloadStatus
import com.localslm.data.PredefinedModel
import com.localslm.data.PredefinedModels

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelDownloadScreen(
    viewModel: ModelDownloadViewModel,
    onNavigateBack: () -> Unit
) {
    val recommendedModels by viewModel.recommendedModels.collectAsState()
    val downloadedModels by viewModel.downloadedModels.collectAsState()
    val downloadProgress by viewModel.downloadProgress.collectAsState()
    val currentDownloadId by viewModel.currentDownloadId.collectAsState()
    val selectedModelId by viewModel.selectedModelId.collectAsState()
    val error by viewModel.error.collectAsState()
    val lastFailedModelId by viewModel.lastFailedModelId.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(error) {
        error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Models") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text("Recommended Models", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Optimized for mobile (Q4 quantization)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(recommendedModels) { model ->
                val isDownloaded = downloadedModels.any {
                    it.path.contains(PredefinedModels.getFilenameForModel(model), ignoreCase = true)
                }
                ModelCard(
                    model = model,
                    isDownloaded = isDownloaded,
                    isDownloading = currentDownloadId == model.id,
                    isFailed = lastFailedModelId == model.id,
                    downloadProgress = if (currentDownloadId == model.id) downloadProgress else null,
                    onDownloadClick = { viewModel.downloadPredefinedModel(model.id) },
                    onCancelClick = { viewModel.cancelDownload() },
                    onRetryClick = { viewModel.retryDownload() }
                )
            }

            item { Divider(modifier = Modifier.padding(vertical = 8.dp)) }

            item {
                Text("Downloaded Models", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }

            if (downloadedModels.isEmpty()) {
                item {
                    Text(
                        "No models downloaded yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            } else {
                items(downloadedModels) { modelInfo ->
                    val isSelected = selectedModelId == modelInfo.id
                    DownloadedModelCard(
                        modelInfo = modelInfo,
                        isSelected = isSelected,
                        onDeleteClick = { viewModel.deleteModel(modelInfo.id) },
                        onSelectClick = { viewModel.selectModel(modelInfo.id) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
fun ModelCard(
    model: PredefinedModel,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    isFailed: Boolean = false,
    downloadProgress: com.localslm.data.DownloadProgress?,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onRetryClick: () -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${model.modelSize} | ${model.ramUsedQ4}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isDownloaded) {
                    Icon(Icons.Default.CheckCircle, "Downloaded", tint = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(model.primaryStrength, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(12.dp))

            if (isDownloading && downloadProgress != null) {
                LinearProgressIndicator(
                    progress = downloadProgress.percentage / 100f,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${downloadProgress.percentage}%", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${downloadProgress.bytesDownloaded / (1024 * 1024)} / ${downloadProgress.totalBytes / (1024 * 1024)} MB",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onCancelClick,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Cancel") }
            } else if (isFailed && !isDownloaded) {
                Button(
                    onClick = onRetryClick,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Retry Download") }
            } else if (!isDownloaded) {
                Button(onClick = onDownloadClick, modifier = Modifier.fillMaxWidth(), enabled = !isDownloading) {
                    Text("Download (~${model.estimatedSizeMB} MB)")
                }
            } else {
                OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth(), enabled = false) {
                    Text("Downloaded")
                }
            }
        }
    }
}

@Composable
fun DownloadedModelCard(
    modelInfo: com.localslm.data.ModelInfo,
    isSelected: Boolean,
    onDeleteClick: () -> Unit,
    onSelectClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        colors = if (isSelected) CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ) else CardDefaults.cardColors()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(modelInfo.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${modelInfo.sizeMB} MB | ${modelInfo.quantization}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isSelected) {
                    Icon(Icons.Default.CheckCircle, "Selected", tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isSelected) {
                    Button(onClick = onSelectClick, modifier = Modifier.weight(1f)) { Text("Select") }
                } else {
                    OutlinedButton(onClick = {}, modifier = Modifier.weight(1f), enabled = false) { Text("Active") }
                }
                OutlinedButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            }
        }
    }
}
