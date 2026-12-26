package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.daqinshihuang.sesame.ui.theme.THEME_ID_CLASSIC
import io.github.daqinshihuang.sesame.ui.theme.THEME_ID_LIQUID_GLASS
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs

/**
 * 主题玻璃渲染后端：按当前生效主题隔离，避免一套全局状态把所有主题带偏。
 * - NATIVE：内置经典，原生不透明 Miuix 卡片/面板，无任何玻璃效果；
 * - KYANT：内置液态玻璃，Kyant0/AndroidLiquidGlass 采样管线；
 * - LEGACY_MIUIX：导入/兼容主题，保持既有 miuix-glass / 兼容布局实现不变。
 */
enum class GlassRenderBackend {
    NATIVE,
    KYANT,
    LEGACY_MIUIX
}

internal val LocalGlassRenderBackend = compositionLocalOf<GlassRenderBackend?> { null }

/** 当前界面深浅色（由 BaseActivity / 主题预览显式提供，避免依赖可能透明的 surface 亮度） */
internal val LocalUiDarkMode = compositionLocalOf<Boolean> { false }

/** 当前页面是否由 BaseActivity 根层铺渐变/背景色（页面脚手架用透明底透出根层背景） */
internal val LocalPageBackdropActive = compositionLocalOf<Boolean> { false }

/** 主题预览里覆盖当前卡片表面色（预览主题未必是当前启用主题） */
internal val LocalCardSurfaceOverride = compositionLocalOf<Color?> { null }

/** 页面脚手架统一背景：有根层背景时透明，否则沿用主题 surface（弹窗/组件仍读不透明 surface） */
@Composable
fun pageContainerColor(): Color =
    if (LocalPageBackdropActive.current) Color.Transparent else MiuixTheme.colorScheme.surface

/**
 * 卡片表面色：与页面共用同一份背景色——背景激活时只叠中性半透明薄幕，
 * 让根层渐变直接透进卡片，不再给卡片另配一套独立底色。
 */
@Composable
fun cardSurfaceColor(): Color {
    LocalCardSurfaceOverride.current?.let { return it }
    if (LocalPageBackdropActive.current) {
        val overlay = ThemePrefs.backdropStyle.cardOverlay(LocalUiDarkMode.current)
        if (overlay != Color.Unspecified) return overlay
    }
    return MiuixTheme.colorScheme.surfaceContainer
}

/** 贴底导航栏（经典非悬浮）表面色：同样共用背景色，薄幕略厚一点保证图标可读 */
@Composable
fun navBarSurfaceColor(): Color {
    LocalCardSurfaceOverride.current?.let { return it.copy(alpha = (it.alpha + 0.18f).coerceAtMost(0.68f)) }
    if (LocalPageBackdropActive.current) {
        val dark = LocalUiDarkMode.current
        val overlay = ThemePrefs.backdropStyle.cardOverlay(dark)
        if (overlay != Color.Unspecified) return overlay.copy(alpha = if (dark) 0.36f else 0.44f)
    }
    return MiuixTheme.colorScheme.surfaceContainer
}

@Composable
fun currentGlassBackend(): GlassRenderBackend =
    LocalGlassRenderBackend.current ?: backendForThemeId(ThemePrefs.activeTheme.id)

fun backendForThemeId(themeId: String): GlassRenderBackend = when {
    themeId.equals(THEME_ID_CLASSIC, ignoreCase = true) -> GlassRenderBackend.NATIVE
    themeId.equals(THEME_ID_LIQUID_GLASS, ignoreCase = true) -> GlassRenderBackend.KYANT
    else -> GlassRenderBackend.LEGACY_MIUIX
}

@Composable
internal fun uiIsDark(): Boolean = LocalUiDarkMode.current
