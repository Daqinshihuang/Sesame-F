package io.github.daqinshihuang.sesame.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/** 把已校验的 APK 交给系统安装器（由用户确认安装）。 */
object UpdateInstaller {

    private const val MIME_APK = "application/vnd.android.package-archive"

    sealed class Result {
        object Started : Result()
        object NeedsPermission : Result()
        data class Failed(val message: String) : Result()
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun install(context: Context, apkFile: File): Result {
        if (!apkFile.isFile) {
            return Result.Failed("安装包文件已丢失，请重新下载")
        }
        if (!canInstallPackages(context)) {
            return Result.NeedsPermission
        }
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        } catch (e: Throwable) {
            return Result.Failed("无法共享安装包：${e.message ?: "未知错误"}")
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "apk", uri)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            Result.Started
        } catch (e: ActivityNotFoundException) {
            Result.Failed("未找到系统安装程序")
        } catch (e: Throwable) {
            Result.Failed("打开系统安装器失败：${e.message ?: "未知错误"}")
        }
    }

    /** 跳转本站「安装未知应用」授权页；失败时退回应用详情页。 */
    fun openInstallPermissionSettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val mainIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
        if (context !is Activity) mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(mainIntent)
            return
        } catch (_: Throwable) {
        }
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        if (context !is Activity) fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(fallback)
        } catch (_: Throwable) {
        }
    }
}
