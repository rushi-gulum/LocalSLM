package com.localslm.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.localslm.LocalSLMApplication
import com.localslm.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class ModelDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val BUFFER_SIZE = 8192
        private const val PROGRESS_UPDATE_INTERVAL = 100 * 1024
        private const val NOTIFICATION_ID = 1001
        private const val MAX_RETRY_COUNT = 3
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString("url") ?: return@withContext Result.failure()
        val modelName = inputData.getString("modelName") ?: return@withContext Result.failure()

        // Check network connectivity before starting
        if (!isNetworkAvailable()) {
            return@withContext Result.retry()
        }

        // Enforce HTTPS
        if (!url.startsWith("https://")) {
            return@withContext Result.failure(
                workDataOf("error" to "Only HTTPS URLs are supported for security")
            )
        }

        try {
            setForeground(createForegroundInfo("Downloading $modelName..."))
            downloadModelFile(url, modelName)
            Result.success()
        } catch (e: java.net.UnknownHostException) {
            if (runAttemptCount < MAX_RETRY_COUNT) {
                Result.retry()
            } else {
                Result.failure(workDataOf("error" to "Host unreachable after $MAX_RETRY_COUNT retries"))
            }
        } catch (e: java.net.SocketTimeoutException) {
            if (runAttemptCount < MAX_RETRY_COUNT) {
                Result.retry()
            } else {
                Result.failure(workDataOf("error" to "Connection timed out after $MAX_RETRY_COUNT retries"))
            }
        } catch (e: java.io.IOException) {
            if (runAttemptCount < MAX_RETRY_COUNT) {
                Result.retry()
            } else {
                Result.failure(workDataOf("error" to "Download failed after retries: ${e.message}"))
            }
        } catch (e: Exception) {
            Result.failure(workDataOf("error" to (e.message ?: "Unknown error")))
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun createForegroundInfo(progressText: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            applicationContext, LocalSLMApplication.DOWNLOAD_CHANNEL_ID
        )
            .setContentTitle("LocalSLM")
            .setContentText(progressText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun downloadModelFile(urlString: String, modelName: String) {
        val fileManager = FileManager(applicationContext)
        val modelDir = fileManager.getModelStoragePath()
        val outputFile = File(modelDir, modelName)
        val tempFile = File(modelDir, "$modelName.tmp")

        val existingBytes = if (tempFile.exists()) tempFile.length() else 0L

        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 30000
            readTimeout = 30000
            instanceFollowRedirects = true
            if (existingBytes > 0) {
                setRequestProperty("Range", "bytes=$existingBytes-")
            }
        }

        connection.connect()

        val responseCode = connection.responseCode
        if (responseCode != HttpURLConnection.HTTP_OK &&
            responseCode != HttpURLConnection.HTTP_PARTIAL) {
            throw Exception("Server returned HTTP $responseCode")
        }

        val totalBytes = if (responseCode == HttpURLConnection.HTTP_PARTIAL) {
            val contentRange = connection.getHeaderField("Content-Range")
            contentRange?.substringAfterLast("/")?.toLongOrNull()
                ?: (connection.contentLengthLong + existingBytes)
        } else {
            if (existingBytes > 0 && responseCode == HttpURLConnection.HTTP_OK) {
                // Server doesn't support range, restart download
                tempFile.delete()
            }
            connection.contentLengthLong
        }

        if (!fileManager.hasSufficientSpace(totalBytes)) {
            throw Exception("Insufficient disk space for download")
        }

        val append = existingBytes > 0 && responseCode == HttpURLConnection.HTTP_PARTIAL

        connection.inputStream.use { input ->
            FileOutputStream(tempFile, append).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                var bytesRead: Int
                var totalBytesRead = if (append) existingBytes else 0L
                var lastProgressUpdate = 0L

                while (input.read(buffer).also { bytesRead = it } != -1) {
                    output.write(buffer, 0, bytesRead)
                    totalBytesRead += bytesRead

                    if (totalBytesRead - lastProgressUpdate >= PROGRESS_UPDATE_INTERVAL) {
                        val percent = if (totalBytes > 0) (totalBytesRead * 100 / totalBytes).toInt() else 0
                        setProgressAsync(
                            workDataOf(
                                "bytesDownloaded" to totalBytesRead,
                                "totalBytes" to totalBytes
                            )
                        )
                        setForeground(createForegroundInfo("Downloading $percent%"))
                        lastProgressUpdate = totalBytesRead
                    }
                }

                setProgressAsync(
                    workDataOf("bytesDownloaded" to totalBytesRead, "totalBytes" to totalBytes)
                )
            }
        }

        // Validate downloaded file
        val validation = fileManager.validateModelFile(tempFile.absolutePath)
        if (validation is FileValidationResult.Invalid) {
            tempFile.delete()
            throw Exception("Downloaded file is not a valid GGUF model: ${validation.reason}")
        }

        // Move temp to final
        if (outputFile.exists()) outputFile.delete()
        if (!tempFile.renameTo(outputFile)) {
            throw Exception("Failed to finalize downloaded file")
        }
    }
}
