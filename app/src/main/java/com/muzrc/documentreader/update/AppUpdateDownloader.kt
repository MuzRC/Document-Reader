package com.muzrc.documentreader.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.muzrc.documentreader.MainActivity
import com.muzrc.documentreader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState

    data class Downloading(
        val fileName: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int
    ) : UpdateDownloadState

    data class ReadyToInstall(
        val apkPath: String,
        val fileName: String,
        val needsInstallPermission: Boolean = false
    ) : UpdateDownloadState

    data class Error(val message: String) : UpdateDownloadState
}

/**
 * Pengurus muat turun APK kemas kini dalam aplikasi menggunakan Foreground Service + WakeLock
 * supaya muat turun berjalan terus-menerus walaupun skrin dimatikan.
 */
object AppUpdateDownloader {
    private val _state = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val state: StateFlow<UpdateDownloadState> = _state.asStateFlow()

    internal fun updateState(newState: UpdateDownloadState) {
        _state.value = newState
    }

    fun reset() {
        if (_state.value !is UpdateDownloadState.Downloading) {
            _state.value = UpdateDownloadState.Idle
        }
    }

    fun startDownload(context: Context, downloadUrl: String, fileName: String) {
        val safeUrl = AppUpdateChecker.sanitizeHttpsUrl(downloadUrl)
        if (safeUrl == null) {
            _state.value = UpdateDownloadState.Error("Pautan muat turun tidak sah (mesti HTTPS).")
            return
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "Document-Reader-update.apk" }
        val intent = Intent(context, AppUpdateDownloadService::class.java).apply {
            action = AppUpdateDownloadService.ACTION_START
            putExtra(AppUpdateDownloadService.EXTRA_URL, safeUrl)
            putExtra(AppUpdateDownloadService.EXTRA_FILE_NAME, safeName)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun cancelDownload(context: Context) {
        val intent = Intent(context, AppUpdateDownloadService::class.java).apply {
            action = AppUpdateDownloadService.ACTION_CANCEL
        }
        runCatching { context.startService(intent) }
        _state.value = UpdateDownloadState.Idle
    }
}

class AppUpdateDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeConnection: HttpURLConnection? = null
    @Volatile
    private var isCancelledByUser: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                isCancelledByUser = true
                cancelActiveDownload(resetStateToIdle = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME)
                    ?.ifBlank { "Document-Reader-update.apk" }
                    ?: "Document-Reader-update.apk"
                if (downloadJob?.isActive == true) {
                    return START_NOT_STICKY
                }
                isCancelledByUser = false
                clearResultNotification()
                startForegroundCompat(buildProgressNotification(fileName, 0, true))
                acquireWakeLock()
                downloadJob = serviceScope.launch {
                    runDownload(url, fileName)
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun clearResultNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(RESULT_NOTIFICATION_ID)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "DocumentReader::UpdateDownloadWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(15 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        }
        wakeLock = null
    }

    private fun cancelActiveDownload(resetStateToIdle: Boolean) {
        downloadJob?.cancel()
        downloadJob = null
        runCatching { activeConnection?.disconnect() }
        activeConnection = null
        releaseWakeLock()
        if (resetStateToIdle) {
            AppUpdateDownloader.updateState(UpdateDownloadState.Idle)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private suspend fun runDownload(initialUrl: String, fileName: String) {
        val updatesDir = AppUpdateInstaller.getUpdatesDir(applicationContext)
        AppUpdateInstaller.cleanOldApks(applicationContext)
        val tempFile = File(updatesDir, "$fileName.part")
        val finalFile = File(updatesDir, fileName)

        try {
            AppUpdateDownloader.updateState(
                UpdateDownloadState.Downloading(
                    fileName = fileName,
                    bytesDownloaded = 0L,
                    totalBytes = -1L,
                    progressPercent = 0
                )
            )

            val connection = openWithRedirects(initialUrl)
            activeConnection = connection
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Gagal memuat turun APK (HTTP $code).")
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L
            var lastNotifyTime = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (currentCoroutineContext().isActive && !isCancelledByUser) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val percent = if (totalBytes > 0L) {
                            ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastNotifyTime >= 500L || percent != lastPercent) {
                            lastNotifyTime = now
                            lastPercent = percent
                            AppUpdateDownloader.updateState(
                                UpdateDownloadState.Downloading(
                                    fileName = fileName,
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                    progressPercent = percent
                                )
                            )
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.notify(
                                PROGRESS_NOTIFICATION_ID,
                                buildProgressNotification(fileName, percent, totalBytes <= 0L)
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (!currentCoroutineContext().isActive || isCancelledByUser) {
                tempFile.delete()
                return
            }

            if (downloaded <= 0L) {
                throw IllegalStateException("Fail APK yang dimuat turun kosong.")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            // Sahkan fail APK sah di latar belakang (Dispatchers.IO) supaya elak installer freeze
            val isValidApk = AppUpdateInstaller.isApkReadable(applicationContext, finalFile)
            if (!isValidApk) {
                finalFile.delete()
                throw IllegalStateException("Fail APK rosak atau tidak lengkap. Sila cuba muat turun semula.")
            }

            val canInstall = AppUpdateInstaller.canInstallPackages(applicationContext)
            AppUpdateDownloader.updateState(
                UpdateDownloadState.ReadyToInstall(
                    apkPath = finalFile.absolutePath,
                    fileName = fileName,
                    needsInstallPermission = !canInstall
                )
            )

            showCompleteNotification(finalFile, fileName, canInstall)

            // Auto-install terus jika kebenaran sudah diberikan (tidak sekat UI thread)
            if (canInstall) {
                AppUpdateInstaller.launchInstallerAsync(applicationContext, finalFile)
            }
        } catch (t: Throwable) {
            tempFile.delete()
            if (t !is CancellationException && !isCancelledByUser) {
                val msg = t.localizedMessage ?: "Ralat semasa memuat turun kemas kini."
                AppUpdateDownloader.updateState(UpdateDownloadState.Error(msg))
                showErrorNotification(msg)
            }
        } finally {
            runCatching { activeConnection?.disconnect() }
            activeConnection = null
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun openWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < MAX_REDIRECTS) {
            val safe = AppUpdateChecker.sanitizeHttpsUrl(currentUrl)
                ?: throw IllegalStateException("Pautan redirect bukan HTTPS.")
            val conn = (URL(safe).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Document-Reader-Android")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Alamat muat turun redirect kosong.")
                }
                currentUrl = location
                redirects++
                continue
            }
            return conn
        }
        throw IllegalStateException("Terlalu banyak redirect semasa memuat turun APK.")
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kemas Kini Aplikasi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Status muat turun dan pemasangan kemas kini Document-Reader."
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildProgressNotification(
        fileName: String,
        percent: Int,
        indeterminate: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AppUpdateDownloadService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle("Memuat turun kemas kini...")
            .setContentText(if (indeterminate) fileName else "$percent% • $fileName")
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(R.drawable.ic_close, "Batal", cancelIntent)
            .build()
    }

    private fun showCompleteNotification(apkFile: File, fileName: String, canInstall: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val contentIntent = if (canInstall) {
            val installIntent = AppUpdateInstaller.buildInstallIntent(this, apkFile)
            if (installIntent != null) {
                PendingIntent.getActivity(
                    this,
                    2,
                    installIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getActivity(
                    this,
                    2,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        } else {
            PendingIntent.getActivity(
                this,
                2,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val text = if (canInstall) {
            "Tekan untuk memasang $fileName."
        } else {
            "Buka aplikasi untuk memberi kebenaran pemasangan APK."
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle("Kemas kini sedia dipasang")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentIntent)
            .build()
        nm.notify(RESULT_NOTIFICATION_ID, notification)
    }

    private fun showErrorNotification(message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle("Muat turun kemas kini gagal")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(RESULT_NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        // Hanya batalkan jika muat turun masih aktif — jangan padam status ReadyToInstall atau notifikasi siap pasang
        if (downloadJob?.isActive == true) {
            cancelActiveDownload(resetStateToIdle = true)
        } else {
            releaseWakeLock()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.muzrc.documentreader.action.START_UPDATE_DOWNLOAD"
        const val ACTION_CANCEL = "com.muzrc.documentreader.action.CANCEL_UPDATE_DOWNLOAD"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_FILE_NAME = "extra_file_name"

        private const val CHANNEL_ID = "app_update_channel"
        private const val PROGRESS_NOTIFICATION_ID = 7001
        private const val RESULT_NOTIFICATION_ID = 7002
        private const val MAX_REDIRECTS = 5
    }
}
