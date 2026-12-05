package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.util.LanguageUtil
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

open class MiuixBaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguageUtil.setLocal(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ViewAppInfo.init(applicationContext)
        setupSystemBars()
    }

    /**
     * 所有 miuix 页面统一用此方法设置内容,保证深色模式跟随 AppConfig。
     */
    protected fun setAppContent(content: @Composable () -> Unit) {
        setContent {
            // 外观偏好：Monet 动态取色（Android 12+，跟随系统壁纸）
            LaunchedEffect(Unit) { LiquidGlass.ensureLoaded(this@MiuixBaseActivity) }
            val monet = LiquidGlass.monetEnabled && LiquidGlass.monetSupported
            val colorSchemeMode = when {
                AppConfig.INSTANCE.followSystem != false ->
                    if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
                AppConfig.INSTANCE.darkMode == true ->
                    if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
                else ->
                    if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
            }
            val controller = remember(colorSchemeMode) {
                ThemeController(colorSchemeMode = colorSchemeMode)
            }
            MiuixTheme(controller) {
                val systemBarColor = MiuixTheme.colorScheme.surface.toArgb()
                LaunchedEffect(systemBarColor) {
                    // 部分 ROM 的三键导航会忽略透明色并显示纯白/纯黑；显式跟随当前主题，
                    // 同时同步窗口底色，覆盖浅色、深色、Monet 以及厂商导航栏差异。
                    window.statusBarColor = systemBarColor
                    window.navigationBarColor = systemBarColor
                    window.setBackgroundDrawable(ColorDrawable(systemBarColor))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.navigationBarDividerColor = systemBarColor
                    }
                }
                content()
            }
        }
    }

    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.navigationBarDividerColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // 关闭系统自动对比度遮罩，否则透明系统栏仍会被加上一层灰色底条
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        val isDark = if (AppConfig.INSTANCE.followSystem != false) {
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        } else {
            AppConfig.INSTANCE.darkMode == true
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}
