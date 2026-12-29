package com.aiguitarcoach.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.aiguitarcoach.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Foreground-service der downloader .gguf-modeller med resume (Range),
 * fremskridts-flow, pause/for fortsæt og annuller.
 * Startes fra Settings via ModelDownloadService.start(...) / .pause() / .cancel()
 */
class ModelDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                DownloadState.cancelled = true
                DownloadState.isDownloading.value = false
                DownloadState.progress.value = 0f
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                DownloadState.paused = true
                return START_STICKY
            }
            ACTION_RESUME -> {
                DownloadState.paused = false
                val url = intent.getStringExtra(EXTRA_URL) ?: DownloadState.currentUrl
                val fileName = intent.getStringExtra(EXTRA_NAME) ?: "model.gguf"
                if (url != null && job?.isActive != true) startDownload(url, fileName)
                return START_STICKY
            }
            else -> {
                val url = intent?.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val fileName = intent.getStringExtra(EXTRA_NAME) ?: "model.gguf"
                DownloadState.cancelled = false
                DownloadState.paused = false
                startDownload(url, fileName)
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startDownload(url: String, fileName: String) {
        DownloadState.currentUrl = url
        ensureChannel()
        startForegroundWithNotification(0f, fileName)
        DownloadState.isDownloading.value = true
        DownloadState.error.value = null

        job = scope.launch {
            val dir = File(filesDir, "models").apply { mkdirs() }
            val target = File(dir, fileName.substringAfterLast('/').ifBlank { "model.gguf" })
            val part = File(dir, target.name + ".part")
            try {
                val resumeFrom = if (part.exists()) part.length() else 0L
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    if (resumeFrom > 0) setRequestProperty("Range", "bytes=$resumeFrom-")
                }
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IllegalStateException("HTTP $code ved download")
                }
                val total = connection.contentLengthLong.let { len ->
                    if (code == HttpURLConnection.HTTP_PARTIAL) resumeFrom + len else len
                }
                val append = code == HttpURLConnection.HTTP_PARTIAL && resumeFrom > 0
                connection.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = resumeFrom
                        while (isActive) {
                            if (DownloadState.cancelled) {
                                runCatching { part.delete() }
                                break
                            }
                            if (DownloadState.paused) {
                                while (DownloadState.paused && isActive) kotlinx.coroutines.delay(300)
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val fraction = if (total > 0) downloaded.toFloat() / total else 0f
                            DownloadState.progress.value = fraction
                            DownloadState.bytesDownloaded.value = downloaded
                            DownloadState.totalBytes.value = total
                            startForegroundWithNotification(fraction, fileName)
                        }
                    }
                }
                connection.disconnect()
                if (!DownloadState.cancelled && part.exists()) {
                    part.renameTo(target)
                    DownloadState.isDownloading.value = false
                    DownloadState.progress.value = 1f
                    DownloadState.completedFile.value = target.absolutePath
                    stopSelf()
                }
            } catch (e: Exception) {
                DownloadState.isDownloading.value = false
                DownloadState.error.value = e.message ?: "Download fejlede"
                stopSelf()
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID, "Model-download", NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun startForegroundWithNotification(progress: Float, fileName: String) {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Henter .gguf-model")
            .setContentText(fileName)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (progress * 100).toInt(), progress <= 0f)
            .setContentIntent(openIntent)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) { /* best effort */ }
    }

    companion object {
        const val ACTION_CANCEL = "com.aiguitarcoach.action.CANCEL_DOWNLOAD"
        const val ACTION_PAUSE = "com.aiguitarcoach.action.PAUSE_DOWNLOAD"
        const val ACTION_RESUME = "com.aiguitarcoach.action.RESUME_DOWNLOAD"
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"

        private const val CHANNEL_ID = "model_download"
        private const val NOTIF_ID = 1001

        fun start(context: Context, url: String, fileName: String) {
            val intent = Intent(context, ModelDownloadService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_NAME, fileName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun pause(context: Context) {
            context.startService(Intent(context, ModelDownloadService::class.java).setAction(ACTION_PAUSE))
        }

        fun resume(context: Context, url: String, name: String) {
            val intent = Intent(context, ModelDownloadService::class.java).apply {
                action = ACTION_RESUME
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_NAME, name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, ModelDownloadService::class.java).setAction(ACTION_CANCEL))
        }
    }
}

/** Globalt (proces-lokalt) download-state som Settings kan observere. */
object DownloadState {
    val isDownloading = MutableStateFlow(false)
    val progress = MutableStateFlow(0f)
    val bytesDownloaded = MutableStateFlow(0L)
    val totalBytes = MutableStateFlow(0L)
    val error = MutableStateFlow<String?>(null)
    val completedFile = MutableStateFlow<String?>(null)

    @Volatile var paused = false
    @Volatile var cancelled = false
    @Volatile var currentUrl: String? = null

    fun reset() {
        progress.value = 0f
        bytesDownloaded.value = 0L
        totalBytes.value = 0L
        error.value = null
        completedFile.value = null
        cancelled = false
        paused = false
    }
}
