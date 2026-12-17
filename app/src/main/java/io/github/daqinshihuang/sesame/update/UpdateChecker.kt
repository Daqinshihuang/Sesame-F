package io.github.daqinshihuang.sesame.update

import io.github.daqinshihuang.sesame.util.HttpClientProvider
import io.github.daqinshihuang.sesame.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 从 GitHub Releases 读取最新版本信息与校验信息。 */
object UpdateChecker {

    const val RELEASES_PAGE = "https://github.com/Daqinshihuang/Sesame-F/releases/latest"
    private const val RELEASES_API =
        "https://api.github.com/repos/Daqinshihuang/Sesame-F/releases?per_page=20"

    private val client: OkHttpClient by lazy {
        HttpClientProvider.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun check(currentVersion: String, preferredSource: String?, includePrerelease: Boolean): UpdateCheckResult {
        val body = try {
            httpGetText(RELEASES_API)
        } catch (e: UpdateException) {
            return UpdateCheckResult.Failed(e.message ?: "检查更新失败")
        } catch (e: IOException) {
            Log.i("AppUpdate", "检查更新网络失败: ${e.message}")
            return UpdateCheckResult.Failed("无法连接 GitHub，请检查网络后重试")
        } catch (t: Throwable) {
            Log.error("AppUpdate", "检查更新失败: ${t.message}")
            return UpdateCheckResult.Failed("检查更新失败：${t.message ?: "未知错误"}")
        }

        return try {
            val releases = JSONArray(body)
            var newest: JSONObject? = null
            var newestVersion: String? = null
            var skippedPrerelease = false
            for (i in 0 until releases.length()) {
                val candidate = releases.optJSONObject(i) ?: continue
                if (candidate.optBoolean("draft", false)) continue
                val version = UpdateVersion.stripV(candidate.optString("tag_name", ""))
                if (version.isEmpty() || UpdateVersion.parse(version) == null) continue
                val prerelease = candidate.optBoolean("prerelease", false) || UpdateVersion.isPrerelease(version)
                if (prerelease && !includePrerelease) {
                    skippedPrerelease = true
                    continue
                }
                if (newest == null || UpdateVersion.compare(version, newestVersion) > 0) {
                    newest = candidate
                    newestVersion = version
                }
            }
            if (newest == null || newestVersion == null) {
                return if (skippedPrerelease) {
                    UpdateCheckResult.UpToDate
                } else {
                    UpdateCheckResult.Failed("未找到可用的 GitHub Release")
                }
            }
            if (!UpdateVersion.isNewer(newestVersion, currentVersion)) {
                return UpdateCheckResult.UpToDate
            }
            val apkAsset = selectApkAsset(newest.optJSONArray("assets"))
                ?: return UpdateCheckResult.Failed("最新版本未提供 APK 安装包")
            val apkName = apkAsset.optString("name", "")
            val apkUrl = apkAsset.optString("browser_download_url", "")
            if (apkUrl.isBlank()) {
                return UpdateCheckResult.Failed("最新版本未提供可下载的安装包地址")
            }
            val shaAsset = findSha256Asset(newest.optJSONArray("assets"), apkName)
            val shaUrl = shaAsset?.optString("browser_download_url", "")?.takeIf { it.isNotBlank() }
                ?: (apkUrl + ".sha256")
            val digest = apkAsset.optString("digest", "")
            val shaFromDigest = if (digest.startsWith("sha256:")) {
                digest.removePrefix("sha256:").lowercase().takeIf { UpdateVerifier.isValidSha256(it) }
            } else {
                null
            }
            val sha256 = shaFromDigest ?: resolveSha256(shaUrl, preferredSource)
            val htmlUrl = newest.optString("html_url", "").takeIf { it.isNotBlank() } ?: RELEASES_PAGE
            UpdateCheckResult.Found(
                UpdateInfo(
                    version = newestVersion,
                    tag = newest.optString("tag_name", "v$newestVersion"),
                    apkUrl = apkUrl,
                    sha256Url = shaUrl,
                    sha256 = sha256,
                    apkSize = apkAsset.optLong("size", 0L),
                    releaseNotes = newest.optString("body", "").orEmpty(),
                    releasePageUrl = htmlUrl
                )
            )
        } catch (t: Throwable) {
            Log.error("AppUpdate", "解析更新信息失败: ${t.message}")
            UpdateCheckResult.Failed("解析更新信息失败")
        }
    }

    /** 下载前兜底获取 .sha256 文本；优先 API 提供的 digest，其次读 .sha256 资产。 */
    internal fun resolveSha256(shaUrl: String, preferredSource: String?): String? {
        for ((_, url) in UpdateSources.candidates(shaUrl, preferredSource)) {
            try {
                val text = httpGetText(url)
                val hash = UpdateVerifier.extractSha256(text)
                if (hash != null) return hash
            } catch (t: Throwable) {
                Log.i("AppUpdate", "获取校验文件失败 source=$url: ${t.message}")
            }
        }
        return null
    }

    private fun httpGetText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UpdateSources.USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val code = response.code
                throw UpdateException(
                    when (code) {
                        403 -> "GitHub API 访问受限（HTTP 403），请稍后重试"
                        404 -> "未找到 GitHub Release（HTTP 404）"
                        else -> "检查更新失败（HTTP $code）"
                    }
                )
            }
            return response.body.string()
        }
    }

    private fun selectApkAsset(assets: JSONArray?): JSONObject? {
        if (assets == null) return null
        var best: JSONObject? = null
        var bestScore = 0
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val url = asset.optString("browser_download_url", "")
            if (url.isBlank()) continue
            val lower = name.lowercase()
            val score = when {
                lower.contains("universal") -> 3
                lower.contains("normal") -> 2
                else -> 1
            }
            if (best == null || score > bestScore) {
                best = asset
                bestScore = score
            }
        }
        return best
    }

    private fun findSha256Asset(assets: JSONArray?, apkName: String): JSONObject? {
        if (assets == null || apkName.isBlank()) return null
        val expected = "$apkName.sha256"
        var fallback: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (name == expected) return asset
            if (fallback == null && name.endsWith(".apk.sha256", ignoreCase = true)) {
                fallback = asset
            }
        }
        return fallback
    }
}
