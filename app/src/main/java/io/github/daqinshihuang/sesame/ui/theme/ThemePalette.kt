package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.clickable
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.glass.glassPanel
import io.github.daqinshihuang.sesame.ui.miuix.liquidGlassStyle
import io.github.daqinshihuang.sesame.ui.miuix.liquidGlassMaterial
import io.github.daqinshihuang.sesame.ui.miuix.LocalLiquidGlassBackdrop
import io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass
import io.github.daqinshihuang.sesame.ui.miuix.GlassLevel
import io.github.daqinshihuang.sesame.ui.miuix.GlassRenderBackend
import io.github.daqinshihuang.sesame.ui.miuix.cardSurfaceColor
import io.github.daqinshihuang.sesame.ui.miuix.currentGlassBackend
import io.github.daqinshihuang.sesame.ui.miuix.uiIsDark
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.luminance

/**
 * 声明式主题运行时调色板：由主题 tokens + 模式（浅/深）解析而来。
 * 字段语义与插画主题/通用主题组件对应，颜色全部来自主题，不引用 Miuix 配色。
 */
data class ThemePalette(
    val cardTop: Color,
    val cardBottom: Color,
    val cardBorder: Color,
    val innerCard: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val titleOnBackdrop: Color,
    val pillBackground: Color,
    val pillText: Color,
    val green: Color,
    val orange: Color,
    val blue: Color,
    val purple: Color,
    val selectedGreen: Color,
    val chartGrid: Color,
    val chartAxis: Color,
    val dialogLight: Color = Color(0xFFF3FAFF),
    val dialogDark: Color = Color(0xFF123049),
    val background: Color = Color(0xFFEAF6FF),
    val surface: Color = Color(0xFFFFFFFF),
    val onSurface: Color = Color(0xFF1B4B68),
    val onSurfaceMuted: Color = Color(0xFF5E8199),
    val outline: Color = Color(0x331E5A7A),
    val error: Color = Color(0xFFB3261E),
    /** 主题包可选的页面背景渐变 token；缺省时宿主按既有样式回退 */
    val backgroundTop: Color? = null,
    val backgroundBottom: Color? = null
)

val IllustratedLightPalette = ThemePalette(
    cardTop = Color(0xE6FFFFFF),
    cardBottom = Color(0xBFDDF1FF),
    cardBorder = Color(0xE6FFFFFF),
    innerCard = Color(0x80FFFFFF),
    divider = Color(0x331E5A7A),
    textPrimary = Color(0xFF1B4B68),
    textSecondary = Color(0xFF3A6A86),
    textMuted = Color(0xFF5E8199),
    titleOnBackdrop = Color.White,
    pillBackground = Color(0xD9FFFFFF),
    pillText = Color(0xFF1B4B68),
    green = Color(0xFF2F9E5B),
    orange = Color(0xFFED7B3B),
    blue = Color(0xFF2D8FD0),
    purple = Color(0xFF7B61D9),
    selectedGreen = Color(0xFF2EBD80),
    chartGrid = Color(0x33204F6B),
    chartAxis = Color(0x66204F6B),
    dialogLight = Color(0xFFF3FAFF),
    dialogDark = Color(0xFF123049),
    background = Color(0xFFEAF6FF),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B4B68),
    onSurfaceMuted = Color(0xFF5E8199),
    outline = Color(0x331E5A7A)
)

val IllustratedDarkPalette = ThemePalette(
    cardTop = Color(0xD9163853),
    cardBottom = Color(0xC20A2236),
    cardBorder = Color(0x33FFFFFF),
    innerCard = Color(0x1FFFFFFF),
    divider = Color(0x33FFFFFF),
    textPrimary = Color(0xFFF1F8FF),
    textSecondary = Color(0xFFD3E4F2),
    textMuted = Color(0xFFA9C4D8),
    titleOnBackdrop = Color.White,
    pillBackground = Color(0x992E5673),
    pillText = Color(0xFFEAF5FF),
    green = Color(0xFF8CE8B0),
    orange = Color(0xFFFFB38A),
    blue = Color(0xFF8DD0FF),
    purple = Color(0xFFC4B2FF),
    selectedGreen = Color(0xFF2EBD80),
    chartGrid = Color(0x33FFFFFF),
    chartAxis = Color(0x66FFFFFF),
    dialogLight = Color(0xFFF3FAFF),
    dialogDark = Color(0xFF123049),
    background = Color(0xFF0D1B2A),
    surface = Color(0xFF163853),
    onSurface = Color(0xFFF1F8FF),
    onSurfaceMuted = Color(0xFFA9C4D8),
    outline = Color(0x33FFFFFF)
)

fun defaultThemePalette(dark: Boolean): ThemePalette =
    if (dark) IllustratedDarkPalette else IllustratedLightPalette

/** 用主题 tokens 的 colors 覆盖默认调色板（未提供的键用默认值） */
fun resolveThemePalette(tokens: ThemeTokens, dark: Boolean): ThemePalette {
    val base = defaultThemePalette(dark)
    val map = tokens.colors(dark)
    if (map.isEmpty()) return base
    fun c(key: String, def: Color): Color = map[key] ?: def
    return ThemePalette(
        cardTop = c("cardTop", base.cardTop),
        cardBottom = c("cardBottom", base.cardBottom),
        cardBorder = c("cardBorder", base.cardBorder),
        innerCard = c("innerCard", base.innerCard),
        divider = c("divider", base.divider),
        textPrimary = c("textPrimary", base.textPrimary),
        textSecondary = c("textSecondary", base.textSecondary),
        textMuted = c("textMuted", base.textMuted),
        titleOnBackdrop = c("titleOnBackdrop", base.titleOnBackdrop),
        pillBackground = c("pillBackground", base.pillBackground),
        pillText = c("pillText", base.pillText),
        green = c("green", base.green),
        orange = c("orange", base.orange),
        blue = c("blue", base.blue),
        purple = c("purple", base.purple),
        selectedGreen = c("selectedGreen", base.selectedGreen),
        chartGrid = c("chartGrid", base.chartGrid),
        chartAxis = c("chartAxis", base.chartAxis),
        dialogLight = c("dialogLight", base.dialogLight),
        dialogDark = c("dialogDark", base.dialogDark),
        background = c("background", base.background),
        surface = c("surface", base.surface),
        onSurface = c("onSurface", base.onSurface),
        onSurfaceMuted = c("onSurfaceMuted", base.onSurfaceMuted),
        outline = c("outline", base.outline),
        error = c("error", base.error),
        backgroundTop = map["backgroundTop"],
        backgroundBottom = map["backgroundBottom"]
    )
}

/** 当前声明式页面的调色板/设计 token（由页面渲染器提供） */
val LocalThemePalette = compositionLocalOf { IllustratedLightPalette }
val LocalThemeTokens = compositionLocalOf { ThemeTokens() }

/** 声明式主题接管经典页面外观时的样式快照（由 MiuixBaseActivity 提供） */
data class HostThemeStyle(
    val palette: ThemePalette,
    val dark: Boolean,
    val tokens: ThemeTokens,
    val backgroundPath: String?
)

val LocalHostThemeStyle = compositionLocalOf<HostThemeStyle?> { null }

/** 主题自己的玻璃卡片容器（纯 Compose 实现，颜色/圆角/阴影全部来自主题 token） */
@Composable
fun ThemeCard(
    modifier: Modifier = Modifier,
    corner: Dp? = null,
    padding: Dp = 14.dp,
    color: Color? = null,
    borderColor: Color? = null,
    radiusOverride: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalThemePalette.current
    val tokens = LocalThemeTokens.current
    val radius = radiusOverride ?: corner ?: tokens.cardRadiusDp.dp
    val shape = RoundedCornerShape(radius)
    val level = LiquidGlass.effectiveLevel
    val glassOn = color == null && level != GlassLevel.OFF
    val backdrop = LocalLiquidGlassBackdrop.current
    val dark = palette.background.luminance() < 0.35f
    val glassStyle = remember(dark, LiquidGlass.refraction) { liquidGlassStyle(dark) }
    if (glassOn && backdrop != null && LiquidGlass.realGlassSupported) {
        // 主题自己的「液态玻璃」选项：使用宿主提供的背景采样层绘制真实玻璃卡片
        Box(
            modifier
                .fillMaxWidth()
                .glassPanel(
                    backdrop = requireNotNull(backdrop),
                    shape = GlassShape(cornerRadius = radius),
                    style = glassStyle,
                    material = liquidGlassMaterial(dark),
                    shading = level == GlassLevel.ENHANCED,
                    shadow = GlassShadows.Regular
                )
        ) {
            Column(Modifier.fillMaxWidth().padding(padding), content = content)
        }
        return
    }
    val glassFallback = glassOn
    val bgModifier = when {
        color != null -> Modifier.background(color)
        glassFallback -> Modifier.background(
            Brush.verticalGradient(
                if (dark) listOf(Color(0xE62A2F3A), Color(0xD91B2029))
                else listOf(Color(0xE6F4F8FC), Color(0xCCE6EEF7))
            )
        )
        else -> Modifier.background(Brush.verticalGradient(listOf(palette.cardTop, palette.cardBottom)))
    }
    val border = borderColor ?: if (glassFallback) {
        Color.White.copy(alpha = if (dark) 0.38f else 0.7f)
    } else {
        palette.cardBorder
    }
    Box(
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (glassFallback) 14.dp else 8.dp,
                shape = shape,
                clip = false,
                ambientColor = tokens.cardShadow,
                spotColor = tokens.cardShadow
            )
            .clip(shape)
            .then(bgModifier)
            .border(if (glassFallback) 1.2.dp else 1.dp, border, shape)
            .padding(padding)
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** 把主题颜色 token 名或 #RRGGBB/#AARRGGBB 解析成颜色；未知 token 返回 fallback */
fun resolveThemeColor(value: String?, palette: ThemePalette, fallback: Color): Color {
    if (value.isNullOrBlank()) return fallback
    if (value.startsWith("#")) {
        return try {
            ThemeParser.parseThemeColor(value, "color")
        } catch (t: Throwable) {
            fallback
        }
    }
    return when (value) {
        "cardTop" -> palette.cardTop
        "cardBottom" -> palette.cardBottom
        "cardBorder" -> palette.cardBorder
        "innerCard" -> palette.innerCard
        "divider" -> palette.divider
        "textPrimary" -> palette.textPrimary
        "textSecondary" -> palette.textSecondary
        "textMuted" -> palette.textMuted
        "titleOnBackdrop" -> palette.titleOnBackdrop
        "pillBackground" -> palette.pillBackground
        "pillText" -> palette.pillText
        "green" -> palette.green
        "orange" -> palette.orange
        "blue" -> palette.blue
        "purple" -> palette.purple
        "selectedGreen" -> palette.selectedGreen
        "chartGrid" -> palette.chartGrid
        "chartAxis" -> palette.chartAxis
        "dialogLight" -> palette.dialogLight
        "dialogDark" -> palette.dialogDark
        "background" -> palette.background
        "surface" -> palette.surface
        "onSurface" -> palette.onSurface
        "onSurfaceMuted" -> palette.onSurfaceMuted
        "outline" -> palette.outline
        "error" -> palette.error
        else -> fallback
    }
}

/** 主题设置/弹窗按钮：声明式主题生效时使用主题自己的按钮颜色与圆角，经典主题回退 Miuix 按钮 */
@Composable
fun ThemeActionButton(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true
) {
    val style = LocalHostThemeStyle.current
    if (style == null) {
        // 经典 / 液态玻璃：不套用 Miuix 默认实色按钮（在深色与彩色背景下是一块死板色块），
        // 与卡片一致共用页面背景，只做半透明胶囊 + 细描边；玻璃主题再叠一层亮边高光。
        val dark = uiIsDark()
        val scheme = MiuixTheme.colorScheme
        val kyant = currentGlassBackend() == GlassRenderBackend.KYANT
        val shape = RoundedCornerShape(percent = 50)
        val cardBg = cardSurfaceColor()
        val fill = when {
            !enabled -> scheme.onSurface.copy(alpha = 0.06f)
            primary -> scheme.primary
            cardBg.alpha < 1f -> cardBg.copy(alpha = (cardBg.alpha + 0.14f).coerceAtMost(0.62f))
            else -> scheme.surfaceContainerHigh
        }
        val fg = when {
            !enabled -> scheme.onSurface.copy(alpha = 0.40f)
            primary -> scheme.onPrimary
            else -> scheme.onBackground
        }
        val borderColor = when {
            primary -> Color.White.copy(alpha = 0.28f)
            kyant -> if (dark) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.70f)
            else -> if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.55f)
        }
        Box(
            Modifier
                .clip(shape)
                .background(fill, shape)
                .border(1.dp, borderColor, shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                text = text,
                style = TextStyle(fontSize = 14.sp, color = fg, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
        }
        return
    }
    val p = style.palette
    val bg = when {
        !enabled -> p.outline
        primary -> p.selectedGreen
        else -> p.pillBackground
    }
    val fg = when {
        !enabled -> p.textMuted
        primary -> if (style.dark) p.background else Color.White
        else -> p.pillText
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(style.tokens.smallCardRadiusDp.dp))
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 14.sp, color = fg, fontWeight = FontWeight.SemiBold),
            maxLines = 1
        )
    }
}
