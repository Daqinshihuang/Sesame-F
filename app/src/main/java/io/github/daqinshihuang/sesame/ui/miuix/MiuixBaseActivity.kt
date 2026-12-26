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
import io.github.daqinshihuang.sesame.ui.theme.ThemeBackgroundImage
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.core.view.WindowCompat
import io.github.daqinshihuang.sesame.data.AppConfig
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import io.github.daqinshihuang.sesame.ui.settings.UiModePolicy
import io.github.daqinshihuang.sesame.util.LanguageUtil
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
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
        ThemePrefs.ensureLoaded(applicationContext)
        setupSystemBars()
    }

    override fun onStop() {
        super.onStop()
        // 主题设置的合并写盘有 120ms 延迟：页面退到后台时立即落一次，避免改动丢失
        ThemePrefs.flushPending(this)
    }

    /**
     * 页面是否自己绘制内置背景。
     * <p>主界面底栏需要采样滚动内容，采样层结构与其它页面不同，
     * 因此由主界面自行绘制，Base 不再重复铺一层。
     */
    protected open val drawsOwnGlassAmbient: Boolean = false

    /**
     * 所有 miuix 页面统一用此方法设置内容,保证深色模式跟随 AppConfig。
     */
    protected fun setAppContent(content: @Composable () -> Unit) {
        setContent {
            // 外观偏好：Monet 动态取色（Android 12+，跟随系统壁纸）
            LaunchedEffect(Unit) { LiquidGlass.ensureLoaded(this@MiuixBaseActivity) }
            val fontScale = ThemePrefs.fontScale
            // 主题管理页固定经典样式，避免主题包异常时管理入口本身被影响
            val classicOnly = this@MiuixBaseActivity is MiuixThemeActivity
            val classicTextStyle = if (classicOnly) "classic" else ThemePrefs.classicTextStyle
            val monet = LiquidGlass.monetEnabled && LiquidGlass.monetSupported
            val followSystem = preferUiFollowSystem()
            val colorSchemeMode = when {
                followSystem ->
                    if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
                preferUiDarkMode() ->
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
                val threeButtonNav = isThreeButtonNavigation()
                // 声明式主题若选择「主题风格」，把主题配色、卡片与背景图映射到经典布局页面
                val hostStyle = if (!classicOnly && classicTextStyle == "theme") ThemePrefs.hostStyle(darkTheme) else null
                // 内置主题选的背景：浅色模式用「浅色背景」，深色模式自动切到「深色背景」，
                // 壁纸明暗与界面明暗始终同侧，卡片与文字才互相衬托得住。
                val activeBackdrop = if (hostStyle == null) {
                    ThemePrefs.backdropStyleFor(darkTheme)
                } else {
                    io.github.daqinshihuang.sesame.ui.theme.BackdropStyle.NONE
                }
                val backdropColor = activeBackdrop.color(darkTheme)
                val adaptedColors = if (threeButtonNav && backdropColor == null) {
                    // 三键导航且没选背景色：部分 ROM 会为系统导航栏强制加一层不透明底色/遮罩，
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
                // 声明式主题若选择「主题风格」，把主题配色、卡片与背景图映射到经典布局页面
                val finalColors = if (hostStyle != null) {
                    val p = hostStyle.palette
                    val onAccent = if (hostStyle.dark) p.background else ComposeColor.White
                    adaptedColors.copy(
                        primary = p.selectedGreen,
                        onPrimary = onAccent,
                        primaryVariant = p.selectedGreen,
                        onPrimaryVariant = onAccent,
                        secondary = p.textMuted,
                        onSecondary = onAccent,
                        secondaryVariant = p.textMuted,
                        onSecondaryVariant = onAccent,
                        background = ComposeColor.Transparent,
                        onBackground = p.textPrimary,
                        onBackgroundVariant = p.textSecondary,
                        surface = ComposeColor.Transparent,
                        onSurface = p.textPrimary,
                        surfaceVariant = p.cardTop,
                        onSurfaceSecondary = p.textSecondary,
                        onSurfaceVariantSummary = p.textMuted,
                        onSurfaceVariantActions = p.textSecondary,
                        surfaceContainer = p.cardTop,
                        onSurfaceContainer = p.textPrimary,
                        onSurfaceContainerVariant = p.textSecondary,
                        surfaceContainerHigh = p.cardTop,
                        onSurfaceContainerHigh = p.textPrimary,
                        surfaceContainerHighest = p.cardTop,
                        onSurfaceContainerHighest = p.textPrimary,
                        outline = p.outline,
                        dividerLine = p.outline,
                        primaryContainer = p.selectedGreen.copy(alpha = if (hostStyle.dark) 0.30f else 0.18f),
                        onPrimaryContainer = p.textPrimary,
                        secondaryContainer = p.selectedGreen.copy(alpha = if (hostStyle.dark) 0.30f else 0.18f),
                        onSecondaryContainer = p.textPrimary,
                        tertiaryContainer = p.selectedGreen.copy(alpha = if (hostStyle.dark) 0.30f else 0.18f),
                        onTertiaryContainer = p.textPrimary,
                        sliderKeyPoint = p.selectedGreen,
                        sliderBackground = p.outline
                    )
                } else {
                    adaptedColors
                }
                // 内置主题选的背景色：只替换页面底色，卡片仍用 surfaceContainer，
                // 页面有了带色调的底，液态玻璃的磨砂/折射才有可衬托的背景。
                val themedColors = if (backdropColor != null && hostStyle == null) {
                    finalColors.copy(background = backdropColor, surface = backdropColor)
                } else {
                    finalColors
                }
                // 壁纸模式下前景反色：深壁纸配浅色文字与深色卡片面，浅壁纸反之。
                // 这同时把标题用的 primary 推向高对比一侧，暗背景下的小节标题不再发灰。
                val backdropActive = backdropColor != null && hostStyle == null
                val contentDark = if (backdropActive) activeBackdrop.darkImage else darkTheme
                // 与底栏选中色同源：按钮、选中态、小节标题都跟着当前壁纸走
                val backdropAccent = if (backdropActive) glassAmbientPalette(activeBackdrop, false).main else colors.primary
                val glassColors = if (backdropActive) {
                    glassInverseColors(themedColors, contentDark, backdropAccent)
                } else {
                    themedColors
                }
                // 外层保留 controller 提供的 ColorSchemeMode，避免 Monet 等组件失去主题模式。
                MiuixTheme(glassColors) {
                    val systemBarColor = (hostStyle?.palette?.background ?: MiuixTheme.colorScheme.surface).toArgb()
                    LaunchedEffect(systemBarColor, contentDark, threeButtonNav, backdropColor) {
                        // 状态栏保持与页面同色；三键导航栏改为透明悬浮，
                        // 让页面底色/内容直接延伸到系统按键下方（按键浮在内容之上）。
                        // 先补一遍 legacy 沉浸标志，避免主题重建后标志被系统还原。
                        applyImmersiveLayoutFlags()
                        window.statusBarColor =
                            if (backdropColor != null && hostStyle == null) Color.TRANSPARENT else systemBarColor
                        // 选了三键导航 + 背景色时，导航栏直接用同一色调：
                        // 继续透明会被系统垫一层白/黑底，按键区就留下一条与页面不同的色带。
                        window.navigationBarColor =
                            if (threeButtonNav && backdropColor != null) systemBarColor else Color.TRANSPARENT
                        window.setBackgroundDrawable(ColorDrawable(systemBarColor))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            window.navigationBarDividerColor = Color.TRANSPARENT
                        }
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !contentDark
                            isAppearanceLightNavigationBars = !contentDark
                        }
                    }
                    // 子页面与首页同源：官方 rememberLayerBackdrop 以页面底色为采样层，
                    // 让 GlassCardColumn 走官方 glassPanel 真玻璃（33+），低版本自动降级模拟卡。
                    val pageBackground = MiuixTheme.colorScheme.surface
                    val cardBackdrop = rememberLayerBackdrop(backgroundColor = pageBackground)
                    // 当前主题自己的字体大小：缩放全部界面文字（首页、日志、配置、设置项与弹窗）
                    val density = LocalDensity.current
                    val scaledDensity = remember(density, fontScale) {
                        Density(density.density, density.fontScale * fontScale)
                    }
                    // 全局移除点按波纹/指示气泡：Miuix 组件读取 LocalIndication.current，
                    // 在内层主题内提供 NoIndication，让底栏与界面的点按反馈更纯净，贴近 c001apk。
                    CompositionLocalProvider(
                        LocalDensity provides scaledDensity,
                        LocalLiquidGlassBackdrop provides cardBackdrop,
                        LocalIndication provides NoIndication,
                        LocalHostThemeStyle provides hostStyle,
                        LocalActiveBackdrop provides activeBackdrop
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            if (hostStyle != null) {
                                ThemeBackgroundImage(
                                    filePath = hostStyle.backgroundPath,
                                    modifier = Modifier.fillMaxSize(),
                                    fallbackColor = hostStyle.palette.background
                                )
                                if (hostStyle.dark) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        hostStyle.tokens.darkScrimTop,
                                                        hostStyle.tokens.darkScrimBottom
                                                    )
                                                )
                                            )
                                    )
                                }
                            } else if (backdropColor != null && !drawsOwnGlassAmbient) {
                                // 内置主题选过背景色：所有页面（含子页面）统一铺一层程序化渐变。
                                // 同一层既是可见背景，也是 GlassCardColumn 的卡片采样源，
                                // 否则卡片只会折射到一块纯色，看起来永远是白卡。
                                val ambientAccent = MiuixTheme.colorScheme.primary
                                GlassAmbientBackground(
                                    dark = contentDark,
                                    accent = ambientAccent,
                                    modifier = Modifier.fillMaxSize().layerBackdrop(cardBackdrop)
                                )
                            }
                            content()
                        }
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

    private fun isDarkTheme(): Boolean = isAppInDarkMode(this)

    // 独立界面进程可能无法写入宿主共享目录里的 appConfig.json：只有写失败才退化到 UI 私有副本
    private fun preferUiFollowSystem(): Boolean = readUiFollowSystem(this)

    private fun preferUiDarkMode(): Boolean = readUiDarkMode(this)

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

/** 与 MiuixBaseActivity 同源的应用深浅色判定，供主题兼容布局复用 */
fun readUiFollowSystem(context: Context): Boolean {
    val sp = context.applicationContext.getSharedPreferences("sesame_f_ui_state", Context.MODE_PRIVATE)
    val appValue: Boolean? = AppConfig.INSTANCE.followSystem
    return UiModePolicy.readFollowSystem(sp.contains("follow_system"), sp.getBoolean("follow_system", true), appValue)
}

fun readUiDarkMode(context: Context): Boolean {
    val sp = context.applicationContext.getSharedPreferences("sesame_f_ui_state", Context.MODE_PRIVATE)
    val appValue: Boolean? = AppConfig.INSTANCE.darkMode
    return UiModePolicy.readDarkMode(sp.contains("dark_mode"), sp.getBoolean("dark_mode", false), appValue)
}

/**
 * 深浅色唯一写入入口：先写共享目录 AppConfig；成功则清掉 UI 私有副本（避免双真源），
 * 失败（独立界面进程写不了共享目录）才把私有副本作为兜底写入。
 */
fun saveUiMode(context: Context, darkMode: Boolean? = null, followSystem: Boolean? = null): Boolean {
    val app = context.applicationContext
    val config = AppConfig.INSTANCE
    if (darkMode != null) config.darkMode = darkMode
    if (followSystem != null) config.followSystem = followSystem
    val saved = AppConfig.save()
    val editor = app.getSharedPreferences("sesame_f_ui_state", Context.MODE_PRIVATE).edit()
    if (UiModePolicy.shouldWriteLegacy(saved)) {
        if (darkMode != null) editor.putBoolean("dark_mode", darkMode)
        if (followSystem != null) editor.putBoolean("follow_system", followSystem)
    } else {
        if (darkMode != null) editor.remove("dark_mode")
        if (followSystem != null) editor.remove("follow_system")
    }
    editor.apply()
    return saved
}

fun isAppInDarkMode(context: Context): Boolean {
    val app = context.applicationContext
    val followSystem = readUiFollowSystem(context)
    return if (followSystem) {
        (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    } else {
        readUiDarkMode(context)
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
