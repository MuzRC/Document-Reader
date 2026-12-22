package com.muzrc.documentreader.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Pengurus pemasangan APK selamat melalui FileProvider.
 * Kesahihan arkib APK disahkan di latar belakang (Dispatchers.IO) sebelum pelancaran,
 * manakala pelancaran installer dijalankan secara tidak menyekat pada Main Thread untuk elak freeze.
 */
object AppUpdateInstaller {

    private const val UPDATES_SUBDIR = "updates"

    fun getUpdatesDir(context: Context): File {
        return File(context.cacheDir, UPDATES_SUBDIR).apply {
            if (!exists()) mkdirs()
        }
    }

    fun cleanOldApks(context: Context) {
        runCatching {
            getUpdatesDir(context).listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                    file.delete()
                }
            }
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun isApkReadable(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() < 1024L) return false
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            info != null && !info.packageName.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent? {
        if (!apkFile.exists() || apkFile.length() < 1024L) return null
        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }.getOrNull()
    }

    fun openInstallPermissionSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Melancarkan installer pada Main Thread secara tidak menyekat (post) supaya elak freeze.
     */
    fun launchInstallerAsync(context: Context, apkFile: File) {
        Handler(Looper.getMainLooper()).post {
            installApk(context, apkFile, verifyArchive = false)
        }
    }

    fun installApk(
        context: Context,
        apkFile: File,
        verifyArchive: Boolean = false
    ): String? {
        if (!apkFile.exists() || apkFile.length() < 1024L) {
            return "Fail APK tidak ditemui atau tidak lengkap. Sila muat turun semula."
        }
        if (verifyArchive && !isApkReadable(context, apkFile)) {
            return "Fail APK tidak sah atau rosak. Sila muat turun semula."
        }
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return "Sila benarkan pemasangan daripada sumber tidak diketahui, kemudian tekan Pasang Sekarang."
        }
        val installIntent = buildInstallIntent(context, apkFile)
            ?: return "Gagal menyediakan fail APK untuk dipasang."
        return runCatching {
            context.startActivity(installIntent)
            null
        }.getOrElse {
            "Tidak dapat membuka pemasang APK: ${it.localizedMessage ?: "Ralat sistem."}"
        }
    }
}
