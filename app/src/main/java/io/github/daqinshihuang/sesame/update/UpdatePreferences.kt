package io.github.daqinshihuang.sesame.update

import android.content.Context

/**
 * 应用内更新独立的偏好存储。
 *
 * 单独使用一个 SharedPreferences，不并入 AppConfig / ConfigV2，避免更新功能与主分支配置结构互相影响，
 * 后续主分支调整配置字段时这里无需跟着迁移。
 */
internal class UpdatePreferences(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()

    var ignoredVersion: String?
        get() = prefs.getString(KEY_IGNORED_VERSION, null)
        set(value) = prefs.edit().putString(KEY_IGNORED_VERSION, value).apply()

    /** 更新渠道，默认稳定版（只检查正式版）。 */
    var updateChannel: String
        get() = prefs.getString(KEY_UPDATE_CHANNEL, UpdateChannel.STABLE.storageValue)
            ?: UpdateChannel.STABLE.storageValue
        set(value) = prefs.edit().putString(KEY_UPDATE_CHANNEL, value).apply()

    var lastSource: String?
        get() = prefs.getString(KEY_LAST_SOURCE, null)
        set(value) = prefs.edit().putString(KEY_LAST_SOURCE, value).apply()

    companion object {
        private const val PREFS_NAME = "sesame_app_update"
        private const val KEY_AUTO_CHECK = "auto_check_enabled"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        private const val KEY_IGNORED_VERSION = "ignored_version"
        private const val KEY_LAST_SOURCE = "last_download_source"
    }
}
