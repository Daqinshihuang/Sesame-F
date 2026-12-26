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
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import io.github.daqinshihuang.sesame.ui.theme.ThemeBackgroundImage
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.neutralBackdropSpec
import androidx.compose.ui.draw.drawBehind
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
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
     * 所有 miuix 页面统一用此方法设置内容,保证深色模式跟随 AppConfig。
     */
    protected fun setAppContent(content: @Composable () -> Unit) {
        setContent {
            // 外观偏好：Monet 动态取色（Android 12+，跟随系统壁纸）
            LaunchedEffect(Unit) { LiquidGlass.ensureLoaded(this@MiuixBaseActivity) }
            val fontScale = ThemePrefs.fontScale
            val uiScale = ThemePrefs.uiScale
            // 主题管理页固定经典样式，避免主题包异常时管理入口本身被影响
            val classicOnly = this@MiuixBaseActivity is MiuixThemeActivity
            val classicTextStyle = if (classicOnly) "classic" else ThemePrefs.classicTextStyle
            // 动态取色与主题背景色/强调色冲突，已从内置主题与示例移除，统一使用主题自身配色
            val systemDark = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            // 深浅色按「当前主题自己的设置」决定：双模式主题可在主题设置里选跟随系统/浅色/深色，
            // 单模式主题由主题包 colorMode 固定（例如只有深色设计的深海极光）。
            val darkTheme = ThemePrefs.isDarkFor(ThemePrefs.activeTheme, systemDark)
            val colorSchemeMode = if (darkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light
            val controller = remember(colorSchemeMode) {
                ThemeController(colorSchemeMode = colorSchemeMode)
            }
            MiuixTheme(controller) {
            val colors = controller.currentColors()
                val threeButtonNav = isThreeButtonNavigation()
                val adaptedColors = if (threeButtonNav) {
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
                // 声明式主题若选择「主题风格」，把主题配色、卡片与背景图映射到经典布局页面
                val hostStyle = if (!classicOnly && classicTextStyle == "theme") ThemePrefs.hostStyle(darkTheme) else null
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
                // 主题玻璃后端：管理/例外页面固定使用原生经典样式
                val glassBackend = backendForThemeId(ThemePrefs.activeTheme.id)
                // 内置主题选的背景色：渐变+柔光画在根层，脚手架底透明，卡片仍用独立表面
                // 三键导航下页面底色必须对齐系统栏纯黑/纯白，否则又会出现分界线，故不叠加渐变。
                val backdropStyle = if (threeButtonNav || hostStyle != null) BackdropStyle.NONE else ThemePrefs.backdropStyle
                val chosenBackdropSpec = backdropStyle.spec(darkTheme)
                // 内置液态玻璃即使选「无」，也用主题表面色 + 淡氛围光作为默认底，避免纯色平涂让玻璃完全不可见
                val kyantDefaultSpec = if (glassBackend == GlassRenderBackend.KYANT && chosenBackdropSpec == null &&
                    !threeButtonNav && hostStyle == null
                ) {
                    neutralBackdropSpec(
                        base = finalColors.surface,
                        accent = finalColors.primary,
                        dark = darkTheme
                    )
                } else null
                val backdropSpec = chosenBackdropSpec ?: kyantDefaultSpec
                val bgSurface = if (backdropSpec != null) backdropStyle.surface(darkTheme) else ComposeColor.Unspecified
                val bgSurfaceHigh = if (backdropSpec != null) backdropStyle.surfaceHigh(darkTheme) else ComposeColor.Unspecified
                val bgAccent = if (backdropSpec != null) backdropStyle.accent(darkTheme) else ComposeColor.Unspecified
                val hasBgSurface = bgSurface != ComposeColor.Unspecified
                val hasBgAccent = bgAccent != ComposeColor.Unspecified
                val onAccent = backdropStyle.onAccent(darkTheme)
                val textPrimary = if (darkTheme) ComposeColor(0xFFF4F7FA) else ComposeColor(0xFF141C24)
                val textSecondary = if (darkTheme) ComposeColor(0xFFD6E0EA) else ComposeColor(0xFF3D4854)
                val textMuted = if (darkTheme) ComposeColor(0xFFB4C0CD) else ComposeColor(0xFF586472)
                var merged = finalColors
                if (hasBgAccent) {
                    val accentContainer = bgAccent.copy(alpha = if (darkTheme) 0.30f else 0.16f)
                    merged = merged.copy(
                        // 只把主强调色换成背景配套色；secondary 保持中性/主题默认，
                        // 否则开关「开」与「关」轨道都会变成同一个强调色，看不出状态变化。
                        primary = bgAccent,
                        onPrimary = onAccent,
                        primaryVariant = bgAccent,
                        onPrimaryVariant = onAccent,
                        primaryContainer = accentContainer,
                        secondaryContainer = accentContainer,
                        tertiaryContainer = accentContainer,
                        sliderKeyPoint = bgAccent
                    )
                }
                if (hasBgSurface) {
                    merged = merged.copy(
                        background = bgSurface,
                        surface = bgSurface,
                        surfaceVariant = bgSurface,
                        surfaceContainer = bgSurface,
                        surfaceContainerHigh = bgSurfaceHigh,
                        surfaceContainerHighest = bgSurfaceHigh
                    )
                }
                // 非主题自带配色页面统一高对比文字色，避免默认主题色在深色/彩色背景下看不清
                if (hostStyle == null) {
                    merged = merged.copy(
                        error = if (darkTheme) ComposeColor(0xFFFF8A80) else ComposeColor(0xFFC62828),
                        onError = if (darkTheme) ComposeColor(0xFF4A0906) else ComposeColor.White,
                        onBackground = textPrimary,
                        onBackgroundVariant = textSecondary,
                        onSurface = textPrimary,
                        onSurfaceSecondary = textSecondary,
                        onSurfaceVariantSummary = textMuted,
                        onSurfaceVariantActions = textSecondary,
                        onSurfaceContainer = textPrimary,
                        onSurfaceContainerVariant = textSecondary,
                        onSurfaceContainerHigh = textPrimary,
                        onSurfaceContainerHighest = textPrimary,
                        onPrimaryContainer = textPrimary,
                        onSecondaryContainer = textPrimary,
                        onTertiaryContainer = textPrimary,
                        outline = textMuted.copy(alpha = 0.45f),
                        dividerLine = textMuted.copy(alpha = 0.28f)
                    )
                }
                val themedColors = merged
                // 外层保留 controller 提供的 ColorSchemeMode，避免 Monet 等组件失去主题模式。
                MiuixTheme(themedColors) {
                    val systemBarColor = (backdropSpec?.base ?: hostStyle?.palette?.background ?: MiuixTheme.colorScheme.surface).toArgb()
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
                    // 子页面与首页同源：官方 rememberLayerBackdrop 以页面底色为采样层，
                    // 让 GlassCardColumn 走官方 glassPanel 真玻璃（33+），低版本自动降级模拟卡。
                    val pageBackground = MiuixTheme.colorScheme.surface
                    val cardBackdrop = rememberLayerBackdrop(backgroundColor = pageBackground)
                    // 当前主题自己的字体大小：缩放全部界面文字（首页、日志、配置、设置项与弹窗）
                    val density = LocalDensity.current
                    // UI 比例与全局字体比例在 Activity 顶层统一生效：主界面、底栏、弹窗与所有子页面整体缩放；
                    // 分界面字体倍率再由 ThemeSectionFontScale 叠加。
                    val scaledDensity = remember(density, fontScale, uiScale) {
                        Density(density.density * uiScale, density.fontScale * fontScale)
                    }
                    // 内置液态玻璃的卡片采样层：录制页面底（渐变或主题默认色），子页面与弹窗内卡片共用
                    val pageBg = if (backdropSpec != null) backdropSpec.base else MiuixTheme.colorScheme.surface
                    val kyantCardBackdrop = if (glassBackend == GlassRenderBackend.KYANT) {
                        rememberKyantLayerBackdrop()
                    } else {
                        null
                    }
                    // 全局移除点按波纹/指示气泡：Miuix 组件读取 LocalIndication.current，
                    // 在内层主题内提供 NoIndication，让底栏与界面的点按反馈更纯净，贴近 c001apk。
                    CompositionLocalProvider(
                        LocalDensity provides scaledDensity,
                        LocalPageBackdropActive provides (backdropSpec != null),
                        LocalGlassRenderBackend provides glassBackend,
                        LocalUiDarkMode provides darkTheme,
                        LocalKyantCardBackdrop provides kyantCardBackdrop,
                        LocalLiquidGlassBackdrop provides cardBackdrop,
                        LocalIndication provides NoIndication,
                        LocalHostThemeStyle provides hostStyle
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            when {
                                hostStyle != null -> {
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
                                }
                                backdropSpec != null -> {
                                    val spec = backdropSpec
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (kyantCardBackdrop != null) {
                                                    Modifier.kyantLayerBackdrop(kyantCardBackdrop)
                                                } else Modifier
                                            )
                                            .drawBehind { spec.draw(this) }
                                    )
                                }
                                kyantCardBackdrop != null -> {
                                    // 液态玻璃「无」背景色：录制主题默认页面底，供卡片磨砂采样
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .kyantLayerBackdrop(kyantCardBackdrop)
                                            .background(pageBg)
                                    )
                                }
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
    val systemDark = (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    // 深浅色按当前主题自己的显示模式设置决定
    return ThemePrefs.isDarkForActive(app, systemDark)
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
