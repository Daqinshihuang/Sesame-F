package io.github.daqinshihuang.sesame.update

import android.content.Context
import android.os.SystemClock
import io.github.daqinshihuang.sesame.util.HttpClientProvider
import io.github.daqinshihuang.sesame.util.Log
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 可取消的下载句柄。 */
class UpdateDownloadHandle {
    @Volatile
    private var cancelled = false

    @Volatile
    private var call: Call? = null

    internal fun isCancelled(): Boolean = cancelled

    internal fun attach(call: Call?) {
        this.call = call
        if (cancelled) call?.cancel()
    }

    internal fun detach(call: Call) {
        if (this.call === call) this.call = null
    }

    fun cancel() {
        cancelled = true
        try {
            call?.cancel()
        } catch (_: Throwable) {
        }
    }
}

class DownloadCancelledException : Exception("下载已取消")

/** 把 APK 下载到应用私有目录，并校验 SHA-256；支持直连/镜像回退。 */
object UpdateDownloader {

    private val client: OkHttpClient by lazy {
        HttpClientProvider.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun download(
        context: Context,
        info: UpdateInfo,
        preferredSource: String?,
        handle: UpdateDownloadHandle,
        onProgress: (downloaded: Long, total: Long) -> Unit,
        onVerifying: () -> Unit,
        onSourceSucceeded: (sourceId: String) -> Unit
    ): File {
        val expectedSha = info.sha256?.takeIf { UpdateVerifier.isValidSha256(it) }
            ?: UpdateChecker.resolveSha256(info.sha256Url ?: (info.apkUrl + ".sha256"), preferredSource)
            ?: throw UpdateException("无法获取安装包校验信息，已取消下载，可尝试浏览器下载")

        val dir = File(context.filesDir, "update")
        if (!dir.exists() && !dir.mkdirs()) {
            throw UpdateException("无法创建更新缓存目录")
        }
        // 更新目录只存放当前安装包；旧版本残留一并清掉
        dir.listFiles()?.forEach { it.deleteRecursively() }
        val safeVersion = info.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "Sesame-F-$safeVersion.apk")
        val part = File(dir, target.name + ".part")

        var lastError: Throwable? = null
        for ((sourceId, url) in UpdateSources.candidates(info.apkUrl, preferredSource)) {
            if (handle.isCancelled()) throw DownloadCancelledException()
            part.delete()
            var call: Call? = null
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", UpdateSources.USER_AGENT)
                    .build()
                val newCall = client.newCall(request)
                call = newCall
                handle.attach(newCall)
                var downloaded = 0L
                var total = info.apkSize
                newCall.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body
                    if (body.contentLength() > 0) total = body.contentLength()
                    FileOutputStream(part).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var lastNotify = 0L
                            while (true) {
                                if (handle.isCancelled()) throw DownloadCancelledException()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastNotify >= 120L || (total > 0 && downloaded >= total)) {
                                    onProgress(downloaded, total)
                                    lastNotify = now
                                }
                            }
                            output.flush()
                            onProgress(downloaded, total)
                        }
                    }
                }
                if (handle.isCancelled()) throw DownloadCancelledException()
                if (info.apkSize > 0 && downloaded != info.apkSize) {
                    throw IOException("安装包大小与 Release 不一致")
                }
                onVerifying()
                val actualSha = UpdateVerifier.sha256(part)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    throw IOException("安装包 SHA-256 校验失败")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                onSourceSucceeded(sourceId)
                return target
            } catch (e: DownloadCancelledException) {
                call?.let { handle.detach(it) }
                part.delete()
                throw e
            } catch (t: Throwable) {
                call?.let { handle.detach(it) }
                part.delete()
                if (handle.isCancelled()) throw DownloadCancelledException()
                lastError = t
                Log.i("AppUpdate", "下载源失败 source=$sourceId: ${t.message}")
            }
        }
        throw UpdateException("下载失败：${lastError?.message ?: "请检查网络后重试"}")
    }
}
