package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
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
                val darkTheme = isDarkTheme()
                val colors = controller.currentColors()
                val adaptedColors = if (isThreeButtonNavigation()) {
                    // 三键导航：部分 ROM 会为系统导航栏强制加一层不透明底色/遮罩，
                    // 页面与其之间就会出现一条明显的分界线，悬浮感被破坏。
                    // 把页面底色对齐到系统栏的纯黑 / 纯白，导航栏保持透明，
                    // 视觉上就只剩三个按键漂浮在内容之上；卡片与强调色仍保留主题。
                    colors.copy(
                        background = if (darkTheme) ComposeColor.Black else ComposeColor.White,
                        surface = if (darkTheme) ComposeColor.Black else ComposeColor.White
                    )
                } else {
                    colors
                }
                // 外层保留 controller 提供的 ColorSchemeMode，避免 Monet 等组件失去主题模式。
                MiuixTheme(adaptedColors) {
                    val systemBarColor = MiuixTheme.colorScheme.surface.toArgb()
                    LaunchedEffect(systemBarColor, darkTheme) {
                        // 状态栏保持与页面同色；三键导航栏改为透明悬浮，
                        // 让页面底色/内容直接延伸到系统按键下方（按键浮在内容之上）。
                        // 先补一遍 legacy 沉浸标志，避免主题重建后标志被系统还原。
                        applyImmersiveLayoutFlags()
                        window.statusBarColor = systemBarColor
                        window.navigationBarColor = Color.TRANSPARENT
                        window.setBackgroundDrawable(ColorDrawable(systemBarColor))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            window.navigationBarDividerColor = Color.TRANSPARENT
                        }
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !darkTheme
                            isAppearanceLightNavigationBars = !darkTheme
                        }
                    }
                    // 子页面与首页同源：用页面底色生成卡片采样层，让 GlassCardColumn 走真实
                    // drawBackdrop（凸面光照 + 折射 + 悬浮投影），而不是退化成旧的模拟卡片。
                    val pageBackground = MiuixTheme.colorScheme.surface
                    val cardBackdrop = rememberCanvasBackdrop { drawRect(pageBackground) }
                    // 全局移除点按波纹/指示气泡：Miuix 组件读取 LocalIndication.current，
                    // 在内层主题内提供 NoIndication，让底栏与界面的点按反馈更纯净，贴近 c001apk。
                    CompositionLocalProvider(
                        LocalLiquidGlassBackdrop provides cardBackdrop,
                        LocalIndication provides NoIndication
                    ) {
                        content()
                    }
                }
            }
        }
    }

    /**
     * 与 c001apk 同款的 legacy 沉浸布局标志。
     *
     * 部分 ROM（ColorOS / HyperOS）只认这套旧标志才会让三键导航栏真正透明；
     * 仅调用 setDecorFitsSystemWindows(false) 时，系统导航栏仍会被垫一层底色，
     * 页面与按键区之间就会出现一条分界线。
     */
    private fun applyImmersiveLayoutFlags() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    }

    private fun isDarkTheme(): Boolean {
        return if (AppConfig.INSTANCE.followSystem != false) {
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        } else {
            AppConfig.INSTANCE.darkMode == true
        }
    }

    private fun isThreeButtonNavigation(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        val resourceId = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        // Android 10+：0 = 三键，1 = 两键，2 = 手势；资源缺失时保持主题，不误判为三键。
        return resourceId != 0 && resources.getInteger(resourceId) == 0
    }

    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyImmersiveLayoutFlags()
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
        val isDark = isDarkTheme()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}

/**
 * 空实现 IndicationNodeFactory：返回的 DrawModifierNode 只绘制内容本身，
 * 不绘制任何点按波纹 / 气泡。该 Compose 版本 LocalIndication 为非空类型、
 * 且旧 IndicationInstance 已被标为 ERROR 级弃用，故走 Modifier.Node API。
 */
private object NoIndication : IndicationNodeFactory {
    // create 每个使用点都会调用，必须返回新的 Modifier.Node（节点不可复用）
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoIndicationNode()

    // IndicationNodeFactory 将 equals/hashCode 声明为 abstract，单例按身份实现
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)

    private class NoIndicationNode : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            // 仅绘制原内容，不叠加波纹 / 气泡
            drawContent()
        }
    }
}
