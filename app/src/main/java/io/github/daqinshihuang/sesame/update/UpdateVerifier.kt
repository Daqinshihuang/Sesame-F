package io.github.daqinshihuang.sesame.update

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

/** 下载包与安装前校验：SHA-256、包名、版本号。 */
object UpdateVerifier {
    private val SHA256_PATTERN = Regex("[0-9a-f]{64}")

    /** 同时接受纯哈希与 sha256sum 的「哈希  文件名」两种格式；非法返回 null。 */
    fun extractSha256(content: String?): String? {
        val trimmed = content?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val separator = trimmed.indexOf(' ')
        val hash = (if (separator >= 0) trimmed.substring(0, separator) else trimmed).lowercase(Locale.US)
        return if (SHA256_PATTERN.matches(hash)) hash else null
    }

    fun isValidSha256(value: String?): Boolean =
        value != null && SHA256_PATTERN.matches(value.lowercase(Locale.US))

    fun sha256(file: File): String {
        FileInputStream(file).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
            val result = StringBuilder(64)
            for (b in digest.digest()) {
                result.append(String.format(Locale.US, "%02x", b))
            }
            return result.toString()
        }
    }

    /**
     * 安装前校验已下载 APK；不通过时抛 [UpdateException]，用户会看到明确原因。
     * <p>APK 签名是否与当前版本一致交给系统安装器判断（root/核心破解环境允许覆盖），
     * 这里只校验内容来源（SHA-256 已在上一步比对）与包名/版本。
     */
    fun verifyDownloadedApk(context: Context, apkFile: File, info: UpdateInfo) {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            ?: throw UpdateException("安装包解析失败，文件可能已损坏")
        if (archive.packageName != context.packageName) {
            throw UpdateException("安装包包名与当前应用不一致，已取消安装")
        }
        if (info.version.isNotBlank() && archive.versionName != info.version) {
            throw UpdateException("安装包版本（${archive.versionName ?: "未知"}）与 Release（${info.version}）不一致")
        }
        val current = pm.getPackageInfo(context.packageName, 0)
        val currentCode = versionCode(current)
        val archiveCode = versionCode(archive)
        if (archiveCode < currentCode) {
            throw UpdateException("安装包版本低于当前版本，已取消安装")
        }
    }

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
}
