package com.localslm.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.localslm.LocalSLMApplication
import com.localslm.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Network access is confined to this user-requested provisioning worker. Inference never calls it. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString("url") ?: return@withContext Result.failure()
        val name = inputData.getString("modelName") ?: return@withContext Result.failure()
        val hash = inputData.getString("sha256") ?: return@withContext Result.failure()
        val expectedSize = inputData.getLong("expectedSize", 0)
        try {
            require(ModelIntegrity.filename(url) == name && ModelIntegrity.validHash(hash)) { "Invalid model download manifest" }
            setForeground(foreground("Downloading model"))
            download(url, name, hash, expectedSize)
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: java.io.IOException) {
            if (runAttemptCount < 3) Result.retry()
            else Result.failure(workDataOf("error" to "Download failed. Check connectivity and available storage."))
        } catch (e: Exception) {
            Result.failure(workDataOf("error" to (e.message ?: "Model verification failed")))
        }
    }

    private fun foreground(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, LocalSLMApplication.DOWNLOAD_CHANNEL_ID)
            .setContentTitle("LocalSLM").setContentText(text).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build()
        return if (Build.VERSION.SDK_INT >= 34) ForegroundInfo(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(1001, notification)
    }

    private suspend fun download(url: String, name: String, hash: String, expectedSize: Long) {
        val files = FileManager(applicationContext)
        val output = ModelIntegrity.file(files.getModelStoragePath(), name)
        require(!output.exists()) { "Model already exists. Delete it before downloading again." }
        val temp = File(output.parentFile, "$name.${hash.take(16)}.tmp")
        val offset = temp.takeIf { it.exists() }?.length() ?: 0L
        require(expectedSize == 0L || expectedSize in 1024..ModelIntegrity.MAX_MODEL_BYTES) { "Invalid expected model size" }
        // Cancellation may leave a fully downloaded file awaiting verification. Finalize it offline.
        if (offset > 0 && offset == expectedSize) {
            val jobContext = currentCoroutineContext()
            val validation = ModelIntegrity.validate(temp, hash) { jobContext.ensureActive() }
            if (validation !is FileValidationResult.Valid) {
                temp.delete()
                error("Completed download failed checksum validation")
            }
            files.recordVerifiedHash(name, hash)
            check(temp.renameTo(output)) { "Cannot finalize verified model" }
            return
        }
        val connection = DownloadPolicy.open(url, offset)
        try {
            val response = connection.responseCode
            require(response == 200 || response == 206) { "Model server returned HTTP $response" }
            val append = response == 206
            val total = if (append) DownloadPolicy.rangeTotal(connection.getHeaderField("Content-Range"), offset)
                else connection.contentLengthLong
            require(total in 1024..ModelIntegrity.MAX_MODEL_BYTES && (expectedSize == 0L || total == expectedSize)) {
                "Missing or unexpected model size"
            }
            if (!append && temp.exists()) check(temp.delete())
            check(files.hasSufficientSpace(total - if (append) offset else 0)) { "Insufficient disk space" }
            var received = if (append) offset else 0L
            var lastUpdate = 0L
            val jobContext = currentCoroutineContext()
            connection.inputStream.use { input -> FileOutputStream(temp, append).use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    jobContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    received += count
                    require(received <= total) { "Download exceeds its declared size" }
                    out.write(buffer, 0, count)
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate >= 1000) {
                        setProgress(workDataOf("bytesDownloaded" to received, "totalBytes" to total))
                        setForeground(foreground("Downloading ${(received * 100 / total)}%"))
                        lastUpdate = now
                    }
                }
                out.fd.sync()
            } }
            if (received != total) throw java.io.IOException("Interrupted model download")
            val validation = ModelIntegrity.validate(temp, hash) { jobContext.ensureActive() }
            require(validation is FileValidationResult.Valid) { (validation as FileValidationResult.Invalid).reason }
            jobContext.ensureActive()
            files.recordVerifiedHash(name, hash)
            check(temp.renameTo(output)) { "Failed to finalize verified model" }
            setProgress(workDataOf("bytesDownloaded" to total, "totalBytes" to total))
        } catch (e: IllegalArgumentException) {
            temp.delete() // Never resume data that failed size, header or checksum verification.
            throw e
        } finally { connection.disconnect() }
    }
}
