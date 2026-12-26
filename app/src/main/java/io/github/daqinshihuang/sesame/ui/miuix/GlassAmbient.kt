package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 内置主题选过背景色时，页面才需要自己铺一层程序化渐变 */
@Composable
internal fun glassAmbientActive(): Boolean =
    LocalHostThemeStyle.current == null && ThemePrefs.backdropStyle != BackdropStyle.NONE

/**
 * 页面容器色：渐变底开启（或声明式主题自带背景图）时透出下层的 ambient 层，
 * 其余情况保持主题 surface，避免弹窗、列表等依赖 surface 的地方变透明。
 */
@Composable
internal fun glassPageContainerColor(): Color =
    if (LocalHostThemeStyle.current != null || glassAmbientActive()) Color.Transparent
    else MiuixTheme.colorScheme.surface

/**
 * 页面玻璃底的程序化渐变：三团青绿柔光 + 顶部白雾 + 一道斜向反光。
 *
 * <p>玻璃必须「有东西可透」：均匀底色上模糊与折射都是恒等变换，换什么色调都只会得到一块更浅的色块。
 * 这里刻意制造亮度和色相的起伏与方向性，卡片与底栏才折得出东西；主界面与所有子页面共用同一份实现，
 * 保证卡片采样层与用户看到的背景完全一致。
 */
internal data class GlassAmbientPalette(val main: Color, val aux: Color, val deep: Color)

/** 八种背景各自独立的撞色组合；深色模式只压暗亮度，保留色相差异。 */
internal fun glassAmbientPalette(style: BackdropStyle, dark: Boolean): GlassAmbientPalette {
    val palette = when (style) {
        BackdropStyle.MIST -> GlassAmbientPalette(Color(0xFF67C587), Color(0xFFC3D96B), Color(0xFF2E6B4F))
        BackdropStyle.DAWN -> GlassAmbientPalette(Color(0xFFFFB45C), Color(0xFFFFE07A), Color(0xFFC85C42))
        BackdropStyle.SUNSET -> GlassAmbientPalette(Color(0xFFF58AA4), Color(0xFFFFB36B), Color(0xFF8C5AA8))
        BackdropStyle.MORNING -> GlassAmbientPalette(Color(0xFF8CC9F2), Color(0xFFFFD39A), Color(0xFF6A83C5))
        BackdropStyle.OCEAN -> GlassAmbientPalette(Color(0xFF5D8FE8), Color(0xFF9B7DE3), Color(0xFF243A78))
        BackdropStyle.RAIN -> GlassAmbientPalette(Color(0xFF65B8C8), Color(0xFF8EA8E8), Color(0xFF36566F))
        BackdropStyle.LAVENDER -> GlassAmbientPalette(Color(0xFFEAA7C0), Color(0xFFC7B4EA), Color(0xFF9B597C))
        BackdropStyle.STONE -> GlassAmbientPalette(Color(0xFF7C8FAE), Color(0xFFA89BC8), Color(0xFF3C455C))
        BackdropStyle.NONE -> GlassAmbientPalette(Color(0xFF63D6A4), Color(0xFFA8DC78), Color(0xFF286B58))
    }
    return if (dark) {
        GlassAmbientPalette(
            main = lerp(palette.main, Color.Black, 0.30f),
            aux = lerp(palette.aux, Color.Black, 0.30f),
            deep = lerp(palette.deep, Color.Black, 0.20f)
        )
    } else {
        palette
    }
}

/** 底栏选中色与当前背景同源，八种配色不再共用一个绿色强调色。 */
@Composable
internal fun glassAmbientAccent(fallback: Color): Color =
    if (glassAmbientActive()) glassAmbientPalette(ThemePrefs.backdropStyle, false).main else fallback

/** 即使设备退回模拟玻璃，也给卡片一点当前配色的染色，避免仍然是一张纯白卡。 */
@Composable
internal fun glassAmbientCardTint(dark: Boolean): Color? =
    if (!glassAmbientActive()) null
    else glassAmbientPalette(ThemePrefs.backdropStyle, dark).main.copy(alpha = if (dark) 0.12f else 0.10f)

internal fun DrawScope.drawGlassAmbient(dark: Boolean, accent: Color) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) {
        return
    }
    val palette = glassAmbientPalette(ThemePrefs.backdropStyle, dark)
    val main = palette.main
    val aux = palette.aux
    val deep = palette.deep
    // 白雾只留少量通透感，避免刚铺好的饱和色又被一层白冲淡。
    drawRect(
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.05f else 0.24f),
                Color.Transparent
            ),
            startY = 0f,
            endY = h * 0.42f
        )
    )
    // 底部与主题强调色呼应，同时给底栏提供比页面中段更明显的色彩变化。
    drawRect(
        Brush.verticalGradient(
            listOf(
                Color.Transparent,
                accent.copy(alpha = if (dark) 0.12f else 0.14f)
            ),
            startY = h * 0.60f,
            endY = h
        )
    )
    // 三团柔光：提高饱和度与明暗差，模糊后仍能辨认颜色，而不是均匀浅绿。
    drawGlassBlob(
        center = Offset(w * 0.86f, h * 0.10f),
        radius = w * 0.70f,
        color = main.copy(alpha = if (dark) 0.58f else 0.68f)
    )
    drawGlassBlob(
        center = Offset(w * 0.10f, h * 0.42f),
        radius = w * 0.55f,
        color = aux.copy(alpha = if (dark) 0.40f else 0.46f)
    )
    drawGlassBlob(
        center = Offset(w * 0.62f, h * 0.92f),
        radius = w * 0.50f,
        color = deep.copy(alpha = if (dark) 0.50f else 0.34f)
    )
    // 斜向反光带：给边缘折射一个可辨认的方向，否则四周亮度一致，看不出「弯」
    drawRect(
        Brush.linearGradient(
            listOf(
                Color.Transparent,
                Color.White.copy(alpha = if (dark) 0.04f else 0.12f),
                Color.Transparent
            ),
            start = Offset(0f, h * 0.12f),
            end = Offset(w, h * 0.48f)
        )
    )
}

/** 柔光团：中心最亮，向外两段衰减到透明，避免出现硬边圆 */
private fun DrawScope.drawGlassBlob(center: Offset, radius: Float, color: Color) {
    if (radius <= 0f || color.alpha <= 0f) {
        return
    }
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = color.alpha * 0.4f), Color.Transparent),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}
