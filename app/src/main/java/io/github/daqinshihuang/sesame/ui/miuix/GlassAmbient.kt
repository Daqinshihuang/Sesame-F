package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.daqinshihuang.sesame.ui.theme.BackdropStyle
import io.github.daqinshihuang.sesame.ui.theme.LocalHostThemeStyle
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 当前生效的壁纸（已按深浅模式选好：浅色模式用「浅色背景」，深色模式用「深色背景」）。
 * 由 [MiuixBaseActivity] 统一计算并提供，页面内各处只读这一份，避免同一屏出现两张壁纸。
 */
internal val LocalActiveBackdrop = staticCompositionLocalOf { BackdropStyle.NONE }

/** 内置主题选过壁纸时，页面才需要自己铺一层壁纸 */
@Composable
internal fun glassAmbientActive(): Boolean =
    LocalHostThemeStyle.current == null && LocalActiveBackdrop.current != BackdropStyle.NONE

/**
 * 有壁纸时界面明暗由壁纸本身决定，而不是只跟随系统夜间模式：
 * 浅色模式下选夜景壁纸，界面自动改用浅色文字与深色卡片，避免文字糊进暗部。
 */
@Composable
internal fun glassContentDark(fallbackDark: Boolean): Boolean =
    if (glassAmbientActive()) LocalActiveBackdrop.current.darkImage else fallbackDark

/**
 * 把主题色板翻到与壁纸相反的一侧，只改前景、卡片面与强调色。
 *
 * <p>[ambient] 是当前壁纸的强调色（与底栏选中色同源）：按钮、选中态、小节标题都用它，
 * 这样每一套壁纸在浅色/深色下的文字与按钮颜色都能像底栏一样各自成立，
 * 而不是所有壁纸共用 Monet 取到的那一个色。
 *
 * <p>不整体替换成官方浅/深色板，是为了保留主题其余色相；
 * background / surface 不动，页面底色仍由调用方决定，避免弹窗误变透明。
 */
internal fun glassInverseColors(base: Colors, contentDark: Boolean, ambient: Color): Colors {
    if (contentDark) {
        // 深壁纸：正文保持中性近白，按钮与小节标题取壁纸色的亮调
        val accent = lerp(ambient, Color.White, 0.30f)
        val onStrong = Color(0xFFF5F8F6)
        val onSecond = Color(0xFFC6CEC9)
        val section = lerp(ambient, Color.White, 0.40f)
        val card = Color(0x61101614)
        return base.copy(
            primary = accent,
            onPrimary = lerp(ambient, Color.Black, 0.78f),
            primaryVariant = accent,
            onPrimaryVariant = lerp(ambient, Color.Black, 0.78f),
            onBackground = onStrong,
            // 官方 SmallTitle（小节标题）默认取 onBackgroundVariant：与底栏选中色同色相，
            // 深壁纸下用它的亮调，既跟随底栏又压得住背景。
            onBackgroundVariant = section,
            onSurface = onStrong,
            onSurfaceSecondary = onSecond,
            onSurfaceVariantSummary = onSecond,
            onSurfaceVariantActions = onStrong.copy(alpha = 0.88f),
            surfaceContainer = card,
            onSurfaceContainer = onStrong,
            onSurfaceContainerVariant = onSecond,
            surfaceContainerHigh = card,
            onSurfaceContainerHigh = onStrong,
            surfaceContainerHighest = card,
            onSurfaceContainerHighest = onStrong,
            outline = Color.White.copy(alpha = 0.26f),
            dividerLine = Color.White.copy(alpha = 0.14f),
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = onStrong,
            secondaryContainer = accent.copy(alpha = 0.18f),
            onSecondaryContainer = onStrong,
            // 官方 TextButton 默认用 secondaryVariant 当底色：不覆盖就会露出主题的浅色，
            // 在壁纸上是一块突兀的小白块，这里改成壁纸色的淡淡一层。
            secondaryVariant = Color.White.copy(alpha = 0.14f),
            onSecondaryVariant = onStrong,
            surfaceVariant = card,
            tertiaryContainer = accent.copy(alpha = 0.18f),
            onTertiaryContainer = onStrong,
            sliderKeyPoint = accent,
            sliderBackground = Color.White.copy(alpha = 0.24f)
        )
    }
    // 浅壁纸：正文保持中性近黑，按钮与小节标题取壁纸色的深调
    val accent = lerp(ambient, Color.Black, 0.42f)
    val onStrong = Color(0xFF16201C)
    val onSecond = Color(0xFF48544E)
    val section = lerp(ambient, Color.Black, 0.52f)
    val card = Color(0x80FFFFFF)
    return base.copy(
        primary = accent,
        onPrimary = Color.White,
        primaryVariant = accent,
        onPrimaryVariant = Color.White,
        onBackground = onStrong,
        // 小节标题（SmallTitle）取 onBackgroundVariant：跟随底栏色相并压深，浅壁纸上依然清晰
        onBackgroundVariant = section,
        onSurface = onStrong,
        onSurfaceSecondary = onSecond,
        onSurfaceVariantSummary = onSecond,
        onSurfaceVariantActions = onStrong.copy(alpha = 0.90f),
        surfaceContainer = card,
        onSurfaceContainer = onStrong,
        onSurfaceContainerVariant = onSecond,
        surfaceContainerHigh = card,
        onSurfaceContainerHigh = onStrong,
        surfaceContainerHighest = card,
        onSurfaceContainerHighest = onStrong,
        outline = Color.Black.copy(alpha = 0.18f),
        dividerLine = Color.Black.copy(alpha = 0.10f),
        primaryContainer = accent.copy(alpha = 0.16f),
        onPrimaryContainer = onStrong,
        secondaryContainer = accent.copy(alpha = 0.14f),
        onSecondaryContainer = onStrong,
        // 官方 TextButton 默认用 secondaryVariant 当底色：覆盖成半透明白，
        // 让它像卡片上的玻璃胶囊，而不是一块死白的小方块。
        secondaryVariant = Color.White.copy(alpha = 0.52f),
        onSecondaryVariant = onStrong,
        surfaceVariant = card,
        tertiaryContainer = accent.copy(alpha = 0.14f),
        onTertiaryContainer = onStrong,
        sliderKeyPoint = accent,
        sliderBackground = Color.Black.copy(alpha = 0.16f)
    )
}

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

/** 六套壁纸对应的强调色；深色模式只压暗亮度，保留色相差异。 */
internal fun glassAmbientPalette(style: BackdropStyle, dark: Boolean): GlassAmbientPalette {
    val palette = when (style) {
        BackdropStyle.MIST -> GlassAmbientPalette(Color(0xFF5DA788), Color(0xFFB8D9B0), Color(0xFF1F5B4A))
        BackdropStyle.DAWN -> GlassAmbientPalette(Color(0xFFE6854E), Color(0xFFAEB5D6), Color(0xFF311D2B))
        BackdropStyle.JADE_DEW -> GlassAmbientPalette(Color(0xFFC9CDD2), Color(0xFFEFF1F3), Color(0xFF4A5058))
        BackdropStyle.DISTANT_HILLS -> GlassAmbientPalette(Color(0xFFB7C7A6), Color(0xFFEFE7D2), Color(0xFF44543C))
        BackdropStyle.OCEAN -> GlassAmbientPalette(Color(0xFF22566C), Color(0xFFE06B63), Color(0xFF0D2635))
        BackdropStyle.CLOUD_TRAIL -> GlassAmbientPalette(Color(0xFF6FA8C8), Color(0xFFE8F2F7), Color(0xFF123547))
        BackdropStyle.NIGHT_SEA_STARS -> GlassAmbientPalette(Color(0xFF2F6E92), Color(0xFF7EC8E3), Color(0xFF07141C))
        BackdropStyle.CRIMSON_FIELD -> GlassAmbientPalette(Color(0xFFD93A3A), Color(0xFF6B4A63), Color(0xFF0D0B12))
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

/** 底栏选中色与当前背景同源，六套配色不再共用一个绿色强调色。 */
@Composable
internal fun glassAmbientAccent(fallback: Color): Color =
    if (glassAmbientActive()) glassAmbientPalette(LocalActiveBackdrop.current, false).main else fallback

/** 即使设备退回模拟玻璃，也给卡片一点当前配色的染色，避免仍然是一张纯白卡。 */
@Composable
internal fun glassAmbientCardTint(dark: Boolean): Color? =
    if (!glassAmbientActive()) null
    else glassAmbientPalette(LocalActiveBackdrop.current, dark).main.copy(alpha = if (dark) 0.12f else 0.10f)

/**
 * 同一张壁纸同时作为可见背景与玻璃采样源。浅色模式只加可读性纱层，
 * 不再叠加程序化光斑，避免壁纸颜色被冲淡或卡片采样到另一套背景。
 */
@Composable
internal fun GlassAmbientBackground(dark: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val style = LocalActiveBackdrop.current
    val imageRes = style.imageRes
    Box(modifier) {
        if (imageRes != null) {
            Image(
                painter = painterResource(imageRes),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val scrim = if (dark) {
                        listOf(
                            Color.Black.copy(alpha = 0.50f),
                            Color.Black.copy(alpha = 0.32f),
                            Color.Black.copy(alpha = 0.54f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.62f),
                            Color.White.copy(alpha = 0.16f),
                            Color.White.copy(alpha = 0.30f)
                        )
                    }
                    drawRect(
                        Brush.verticalGradient(
                            0f to scrim[0],
                            0.46f to scrim[1],
                            1f to scrim[2]
                        )
                    )
                }
            )
        } else {
            Box(Modifier.fillMaxSize().drawBehind { drawGlassAmbient(dark, accent, style) })
        }
    }
}

internal fun DrawScope.drawGlassAmbient(dark: Boolean, accent: Color, style: BackdropStyle) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) {
        return
    }
    val palette = glassAmbientPalette(style, dark)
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
