package com.gemmatoolkit.core.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.core.model.ToolkitPrefs
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val prefs: ToolkitPrefs
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelId = inputData.getString(KEY_MODEL_ID)
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Missing model ID."))
        val spec = ModelSpec.fromId(modelId)
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown model: $modelId"))

        if (prefs.isModelVerifiedReady(spec)) {
            return@withContext Result.success(
                workDataOf(KEY_STAGE to STAGE_READY, KEY_MODEL_ID to spec.id)
            )
        }

        ensureNotificationChannel()
        val partialFile = prefs.partialFile(spec)
        val modelFile = prefs.modelFile(spec)
        val markerFile = prefs.verifiedMarker(spec)
        val existingBytes = if (partialFile.exists()) partialFile.length() else 0L

        setForegroundSafe(createNotification(spec, existingBytes, spec.exactBytes, verifying = false))

        try {
            val remainingNeeded = (spec.exactBytes - existingBytes).coerceAtLeast(0L)
            val freeBytes = runCatching { StatFs(prefs.modelsDir().absolutePath).availableBytes }
                .getOrDefault(0L)
            if (freeBytes < remainingNeeded + 200_000_000L) {
                return@withContext Result.failure(
                    workDataOf(
                        KEY_ERROR to "Not enough storage. Need about ${ModelSpec.formatBinaryGb(remainingNeeded + 200_000_000L)} free.",
                        KEY_MODEL_ID to spec.id
                    )
                )
            }

            // Skip network if partial file already matches exact size; just verify SHA-256.
            var totalBytes = spec.exactBytes
            var downloaded = existingBytes

            if (existingBytes < spec.exactBytes) {
                val conn = openWithRedirects(spec.downloadUrl, existingBytes)
                try {
                    val code = conn.responseCode
                    if (code == 416 && existingBytes == spec.exactBytes) {
                        downloaded = existingBytes
                    } else {
                        val isResume = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                        if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                            if (code in 500..599 || code == 429) {
                                return@withContext Result.retry()
                            }
                            return@withContext Result.failure(
                                workDataOf(
                                    KEY_ERROR to "Download server returned HTTP $code.",
                                    KEY_MODEL_ID to spec.id
                                )
                            )
                        }

                        val contentLength = conn.contentLengthLong
                        totalBytes = when {
                            isResume && contentLength > 0L -> existingBytes + contentLength
                            !isResume && contentLength > 0L -> contentLength
                            else -> spec.exactBytes
                        }

                        downloaded = if (isResume) existingBytes else 0L
                        if (!isResume && partialFile.exists()) {
                            partialFile.delete()
                        }

                        RandomAccessFile(partialFile, "rw").use { raf ->
                            if (isResume) raf.seek(existingBytes) else raf.setLength(0L)

                            val buffer = ByteArray(128 * 1024)
                            var lastUpdateMs = 0L
                            var lastBytes = downloaded
                            var smoothedSpeed = 0.0

                            conn.inputStream.buffered(256 * 1024).use { input ->
                                while (!isStopped) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    raf.write(buffer, 0, read)
                                    downloaded += read

                                    val now = System.currentTimeMillis()
                                    val elapsed = now - lastUpdateMs
                                    if (lastUpdateMs == 0L || elapsed >= 350L) {
                                        val deltaBytes = downloaded - lastBytes
                                        if (lastUpdateMs != 0L && elapsed > 0L) {
                                            val instSpeed = deltaBytes * 1000.0 / elapsed
                                            smoothedSpeed = if (smoothedSpeed == 0.0) instSpeed
                                            else smoothedSpeed * 0.7 + instSpeed * 0.3
                                        }
                                        val remaining = (totalBytes - downloaded).coerceAtLeast(0L)
                                        val eta = if (smoothedSpeed > 1024.0) (remaining / smoothedSpeed).toLong() else -1L

                                        setProgress(
                                            workDataOf(
                                                KEY_STAGE to STAGE_DOWNLOADING,
                                                KEY_MODEL_ID to spec.id,
                                                KEY_BYTES_DOWNLOADED to downloaded,
                                                KEY_TOTAL_BYTES to totalBytes,
                                                KEY_SPEED_BPS to smoothedSpeed,
                                                KEY_ETA_SECONDS to eta
                                            )
                                        )
                                        notify(createNotification(spec, downloaded, totalBytes, verifying = false))
                                        lastUpdateMs = now
                                        lastBytes = downloaded
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }

            if (isStopped) {
                return@withContext Result.retry()
            }

            if (downloaded != spec.exactBytes && partialFile.length() != spec.exactBytes) {
                // Incomplete stream — retry with Range resume.
                return@withContext Result.retry()
            }

            // SHA-256 verification
            setProgress(
                workDataOf(
                    KEY_STAGE to STAGE_VERIFYING,
                    KEY_MODEL_ID to spec.id,
                    KEY_BYTES_DOWNLOADED to spec.exactBytes,
                    KEY_TOTAL_BYTES to spec.exactBytes
                )
            )
            setForegroundSafe(createNotification(spec, spec.exactBytes, spec.exactBytes, verifying = true))

            val actualSha = computeSha256(partialFile)
            if (!actualSha.equals(spec.sha256, ignoreCase = true)) {
                partialFile.delete()
                return@withContext Result.failure(
                    workDataOf(
                        KEY_ERROR to "Checksum verification failed. Please retry download.",
                        KEY_MODEL_ID to spec.id
                    )
                )
            }

            // Atomic move from temp .part file to final model file
            if (modelFile.exists()) modelFile.delete()
            val moved = partialFile.renameTo(modelFile)
            if (!moved) {
                partialFile.copyTo(modelFile, overwrite = true)
                partialFile.delete()
            }
            markerFile.writeText(actualSha)

            Result.success(workDataOf(KEY_STAGE to STAGE_READY, KEY_MODEL_ID to spec.id))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                Result.failure(
                    workDataOf(
                        KEY_ERROR to (e.message ?: "Download failed. Check your connection."),
                        KEY_MODEL_ID to spec.id
                    )
                )
            }
        }
    }

    private suspend fun setForegroundSafe(notification: Notification) {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
        runCatching { setForeground(info) }
    }

    private fun createNotification(
        spec: ModelSpec,
        downloaded: Long,
        total: Long,
        verifying: Boolean
    ): Notification {
        val cancelIntent = WorkManager.getInstance(applicationContext)
            .createCancelPendingIntent(id)
        val pct = ((downloaded.toFloat() / total.coerceAtLeast(1L).toFloat()) * 100f)
            .toInt()
            .coerceIn(0, 100)

        val contentText = if (verifying) {
            "Verifying ${spec.displayName} checksum…"
        } else {
            "$pct% · ${ModelSpec.formatBinaryGb(downloaded)} of ${ModelSpec.formatBinaryGb(total)}"
        }

        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (verifying) "Finalizing ${spec.displayName}" else "Downloading ${spec.displayName}")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, if (verifying) 100 else pct, verifying)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    private fun notify(notification: Notification) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Model downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progress notifications for downloading Gemma 4 models"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun openWithRedirects(initialUrl: String, rangeStart: Long): HttpURLConnection {
        var url = initialUrl
        var redirects = 0
        while (redirects < 10) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", "GemmaToolKit-Android/1.0")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            conn.connect()
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header.")
                url = URL(URL(url), loc).toString()
                redirects++
                continue
            }
            return conn
        }
        throw IllegalStateException("Too many redirects while downloading model.")
    }

    private fun computeSha256(file: java.io.File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        FileInputStream(file).use { input ->
            while (!isStopped) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CHANNEL_ID = "model_download_channel"
        const val NOTIFICATION_ID = 1001
        private const val MAX_RETRIES = 4

        const val KEY_MODEL_ID = "model_id"
        const val KEY_STAGE = "stage"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_SPEED_BPS = "speed_bps"
        const val KEY_ETA_SECONDS = "eta_seconds"
        const val KEY_ERROR = "error"

        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_VERIFYING = "verifying"
        const val STAGE_READY = "ready"

        fun uniqueWorkName(spec: ModelSpec): String = "model_download_${spec.id}"
    }
}
