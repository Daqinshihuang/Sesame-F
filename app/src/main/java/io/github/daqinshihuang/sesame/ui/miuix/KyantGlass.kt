package io.github.daqinshihuang.sesame.ui.miuix

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 内置「液态玻璃」专属的 Kyant 采样源（卡片/顶栏与底栏分开录制，避免自采样） */
internal val LocalKyantCardBackdrop = compositionLocalOf<Backdrop?> { null }
internal val LocalKyantNavBackdrop = compositionLocalOf<Backdrop?> { null }

// 内置液态玻璃不按低端机字段关闭采样：关掉后卡片/底栏会直接退化成不透明原生块，
// 失去主题本身的视觉意义；只在系统确实没有 RenderEffect（Android 12 以下）时降级。
private fun kyantGlassUsable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private fun kyantCardSurface(dark: Boolean): Color =
    if (dark) Color(0xFF10161B).copy(alpha = 0.30f) else Color.White.copy(alpha = 0.24f)

private fun kyantCardHighlight(dark: Boolean): Highlight =
    Highlight(width = 1.dp, alpha = if (dark) 0.85f else 0.95f)

private fun kyantCardShadow(dark: Boolean): Shadow = Shadow(
    radius = 24.dp,
    offset = DpOffset(0.dp, 8.dp),
    color = Color.Black.copy(alpha = if (dark) 0.36f else 0.16f)
)

/**
 * 内置「液态玻璃」卡片：Kyant0/AndroidLiquidGlass 管线（vibrancy + blur + lens + highlight + shadow）。
 * 只在内置液态玻璃主题使用，不影响导入/兼容主题的 miuix-glass 路径。
 */
@Composable
fun KyantGlassCardColumn(
    modifier: Modifier = Modifier,
    showShadow: Boolean = true,
    specular: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val backdrop = LocalKyantCardBackdrop.current
    val dark = uiIsDark()
    val shape = remember { RoundedCornerShape(24.dp) }
    if (backdrop == null || !kyantGlassUsable()) {
        // 低版本/未提供采样层时退化，避免透明卡片失去边界
        NativeCardColumn(modifier = modifier, showShadow = showShadow, content = content)
        return
    }
    Box(
        modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    colorControls(
                        brightness = if (dark) 0f else 0.14f,
                        saturation = 1.55f
                    )
                    blur(4.dp.toPx())
                    lens(24.dp.toPx(), 48.dp.toPx(), depthEffect = true)
                },
                highlight = { kyantCardHighlight(dark) },
                shadow = if (showShadow) ({ kyantCardShadow(dark) }) else null,
                onDrawSurface = {
                    drawRect(kyantCardSurface(dark))
                    // 顶部柔光：让玻璃面在深色下也有厚度，不再是一块平涂深灰
                    drawRect(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (dark) 0.10f else 0.20f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.46f
                        )
                    )
                }
            )
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** 通用 Kyant 液态玻璃卡片修饰（主题管理等自定义卡片复用同一管线） */
@Composable
fun Modifier.kyantGlassCard(shape: Shape = RoundedCornerShape(24.dp)): Modifier {
    val backdrop = LocalKyantCardBackdrop.current
    val dark = uiIsDark()
    if (backdrop == null || !kyantGlassUsable()) return this
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            colorControls(brightness = if (dark) 0f else 0.14f, saturation = 1.55f)
            blur(4.dp.toPx())
            lens(24.dp.toPx(), 48.dp.toPx(), depthEffect = true)
        },
        highlight = { kyantCardHighlight(dark) },
        shadow = { kyantCardShadow(dark) },
        onDrawSurface = {
            drawRect(kyantCardSurface(dark))
            drawRect(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.10f else 0.20f),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = size.height * 0.46f
                )
            )
        }
    )
}

/** 内置「液态玻璃」玻璃胶囊（分类标签/芯片）：Kyant 采样 + 主色浅染。 */
@Composable
fun KyantGlassCapsule(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    val backdrop = LocalKyantCardBackdrop.current
    val dark = uiIsDark()
    val scheme = MiuixTheme.colorScheme
    val shape = remember { Capsule() }
    if (backdrop == null || !kyantGlassUsable()) {
        NativeGlassCapsule(modifier = modifier, contentPadding = contentPadding, content = content)
        return
    }
    Row(
        modifier = modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(2.dp.toPx())
                    lens(16.dp.toPx(), 32.dp.toPx(), depthEffect = true)
                },
                highlight = { Highlight(width = 1.dp, alpha = if (dark) 0.8f else 0.92f) },
                shadow = null,
                onDrawSurface = {
                    drawRect(scheme.primary.copy(alpha = if (dark) 0.24f else 0.16f))
                }
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

/** 内置「液态玻璃」顶栏/搜索玻璃头：采样页面背景并叠加柔光。 */
@Composable
fun KyantGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalKyantCardBackdrop.current
    val dark = uiIsDark()
    if (backdrop == null || !kyantGlassUsable()) {
        NativeGlassSurface(modifier = modifier, shape = shape, content = content)
        return
    }
    Box(
        modifier
            .clip(shape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    colorControls(brightness = if (dark) 0f else 0.12f, saturation = 1.5f)
                    blur(4.dp.toPx())
                    lens(20.dp.toPx(), 40.dp.toPx(), depthEffect = true)
                },
                highlight = { Highlight(width = 1.dp, alpha = if (dark) 0.75f else 0.9f) },
                shadow = null,
                onDrawSurface = {
                    drawRect(if (dark) Color(0xFF10161B).copy(alpha = 0.34f) else Color.White.copy(alpha = 0.24f))
                }
            )
    ) {
        content()
    }
}

/**
 * 内置「液态玻璃」悬浮底栏：直接复用 Kyant0/AndroidLiquidGlass 的 LiquidBottomTabs 组件。
 * 固定预设：整栏 vibrancy + blur(8dp) + lens(24dp)，选中胶囊按下折射/色散 + 交互光斑，支持拖拽吸附。
 */
@Composable
fun KyantFloatingNavBar(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val backdrop = LocalKyantNavBackdrop.current
    val dark = uiIsDark()
    val scheme = MiuixTheme.colorScheme
    if (backdrop == null || !kyantGlassUsable() || items.isEmpty()) {
        NativeFloatingNavBar(items = items, selectedIndex = selectedIndex, onSelect = onSelect, modifier = modifier)
        return
    }
    val latestSelected by rememberUpdatedState(selectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    LiquidBottomTabs(
        selectedTabIndex = { latestSelected },
        onTabSelected = { latestOnSelect(it) },
        backdrop = backdrop,
        tabsCount = items.size,
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(64.dp),
        isLightTheme = !dark,
        accentColor = scheme.primary,
        glass = true,
        refraction = 1f,
        containerColor = if (dark) Color(0xFF121212).copy(alpha = 0.36f) else Color(0xFFFAFAFA).copy(alpha = 0.26f),
        selectedSurface = if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.26f),
        staticGlass = true
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            LiquidBottomTab(onClick = { onSelect(index) }) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (selected) scheme.primary else scheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(23.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) scheme.primary else scheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}
