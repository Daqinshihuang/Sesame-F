package io.github.daqinshihuang.sesame.ui.theme

import android.content.Context
import io.github.daqinshihuang.sesame.BuildConfig
import java.io.File

/**
 * 共存测试包内置示例主题：仅当 APK 的 `assets/bundled_themes/` 里带有 `.sftheme` 时生效
 * （目前仅 coexist 渠道打包示例主题；正式 normal 包没有该目录，调用直接返回）。
 *
 * 首次启动或应用版本变化时把示例主题自动导入到已安装主题列表，方便拿到测试包的人直接体验；
 * 导入复用 [ThemeStore] 的同一套安全校验与替换流程。用户手动删除示例主题后，同版本重启不会强制装回。
 */
object BundledThemeInstaller {
    private const val ASSET_DIR = "bundled_themes"
    private const val PREFS_NAME = "sesame_bundled_themes"
    private const val KEY_SIGNATURE = "installed_signature"

    @JvmStatic
    fun ensureInstalled(context: Context) {
        val app = context.applicationContext
        val names = try {
            app.assets.list(ASSET_DIR)?.filter { it.endsWith(".sftheme", ignoreCase = true) }?.sorted().orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        if (names.isEmpty()) return
        val signature = "${BuildConfig.VERSION_NAME}#${BuildConfig.VERSION_CODE}#${names.joinToString(",")}"
        val sp = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getString(KEY_SIGNATURE, null) == signature) return

        var allOk = true
        for (name in names) {
            val temp = File(app.cacheDir, "bundled-$name")
            try {
                app.assets.open("$ASSET_DIR/$name").use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                val prepared = ThemeStore.prepareImport(app, temp)
                ThemeStore.commitImport(app, prepared)
            } catch (t: Throwable) {
                allOk = false
            } finally {
                temp.delete()
            }
        }
        if (allOk) sp.edit().putString(KEY_SIGNATURE, signature).apply()
    }
}
