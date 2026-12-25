package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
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
internal fun DrawScope.drawGlassAmbient(dark: Boolean, accent: Color) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) {
        return
    }
    val main = if (dark) Color(0xFF2B6E58) else Color(0xFF63D6A4)
    val aux = if (dark) Color(0xFF3E7A46) else Color(0xFFA8DC78)
    val deep = if (dark) Color(0xFF0A2B22) else Color(0xFF286B58)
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
