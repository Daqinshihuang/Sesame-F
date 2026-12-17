package io.github.daqinshihuang.sesame.update

/** 从 GitHub Release 解析出的可安装更新信息。 */
data class UpdateInfo(
    val version: String,
    val tag: String,
    val apkUrl: String,
    val sha256Url: String?,
    val sha256: String?,
    val apkSize: Long,
    val releaseNotes: String,
    val releasePageUrl: String
)

/** 检查更新的结果。 */
sealed class UpdateCheckResult {
    data class Found(val info: UpdateInfo) : UpdateCheckResult()
    object UpToDate : UpdateCheckResult()
    data class Failed(val message: String) : UpdateCheckResult()
}

/** 更新渠道：默认稳定版（仅正式版），测试版额外包含 beta / pre 预览版。 */
enum class UpdateChannel(val storageValue: String) {
    STABLE("stable"),
    BETA("beta");

    val includesPrerelease: Boolean
        get() = this == BETA
}

/** 更新流程里可向用户展示的错误。 */
class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)
