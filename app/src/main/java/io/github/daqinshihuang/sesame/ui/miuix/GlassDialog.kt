package io.github.daqinshihuang.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawBackdrop as kyantDrawBackdrop
import com.kyant.backdrop.effects.blur as kyantBlur
import com.kyant.backdrop.effects.colorControls as kyantColorControls
import com.kyant.backdrop.effects.lens as kyantLens
import com.kyant.backdrop.highlight.Highlight as KyantHighlight
import com.kyant.backdrop.shadow.Shadow as KyantShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.theme.ThemePrefs
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 弹窗统一外观：半透明玻璃底 + 顶部柔光 + 加深描边。
 *
 * <p>观感对齐悬浮底栏的液玻：底栏能采样页面内容是因为它和内容同处一个 window；
 * 弹窗是独立 window，拿不到页面 backdrop，所以这里走底栏那套「无模糊降级」画法——
 * 半透明白、顶部镜面高光、白色亮边，视觉上与底栏是同一材质。
 *
 * <p>所有自绘弹窗都用它，避免每个页面各写一套底色与描边，出现「有的框深、有的框浅」。
 */
@Composable
fun GlassDialogCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    val dark = uiIsDark()
    when (currentGlassBackend()) {
        GlassRenderBackend.NATIVE -> {
            Box(
                modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 6.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = Color(0x1C000000),
                        spotColor = Color(0x22000000)
                    )
                    .clip(shape)
                    .background(scheme.surfaceContainer, shape)
            ) {
                Column(Modifier.padding(contentPadding), content = content)
            }
            return
        }
        GlassRenderBackend.KYANT -> {
            // 弹窗是独立 window，无法采样页面：用当前背景色方案生成 CanvasBackdrop 再走 Kyant 管线
            val previewSpec = ThemePrefs.backdropStyle.spec(dark)
                ?: io.github.daqinshihuang.sesame.ui.theme.neutralBackdropSpec(
                    base = scheme.surface, accent = scheme.primary, dark = dark
                )
            val canvasBackdrop = rememberCanvasBackdrop { previewSpec.draw(this) }
            val fill = if (dark) Color(0xFF121212).copy(alpha = 0.46f) else Color(0xFFFAFAFA).copy(alpha = 0.56f)
            Box(
                modifier
                    .fillMaxWidth()
                    .kyantDrawBackdrop(
                        backdrop = canvasBackdrop,
                        shape = { shape },
                        effects = {
                            kyantColorControls(
                                brightness = if (dark) 0f else 0.18f,
                                saturation = 1.5f
                            )
                            kyantBlur((if (dark) 8f else 12f).dp.toPx())
                            kyantLens(24.dp.toPx(), 48.dp.toPx(), depthEffect = true)
                        },
                        highlight = { KyantHighlight.Plain },
                        shadow = { KyantShadow(radius = 28.dp, color = Color.Black.copy(alpha = if (dark) 0.42f else 0.16f)) },
                        onDrawSurface = { drawRect(fill) }
                    )
            ) {
                Column(Modifier.padding(contentPadding), content = content)
            }
            return
        }
        GlassRenderBackend.LEGACY_MIUIX -> Unit
    }
    // 深色档用玻璃基底压暗，浅色档用白玻璃；两者都留一点透明度，让弹窗后面的页面透出来
    val fill = if (dark) {
        // 深色档：接近底栏玻璃基底的深灰，保留一点透明度透出页面
        Color(0xFF1B1B1E).copy(alpha = 0.94f)
    } else {
        Color.White.copy(alpha = 0.86f)
    }
    val borderBrush = Brush.verticalGradient(
        if (dark) {
            listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.18f))
        } else {
            listOf(Color.White.copy(alpha = 0.98f), scheme.onSurface.copy(alpha = 0.14f))
        }
    )
    Box(
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = 26.dp,
                shape = shape,
                clip = false,
                ambientColor = if (dark) Color(0x22000000) else Color(0x1A000000),
                spotColor = if (dark) Color(0x40000000) else Color(0x30000000)
            )
            .clip(shape)
            .background(fill, shape)
            .drawBehind {
                // 顶部柔光：与底栏同一手法的镜面反射，让玻璃「有厚度」
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.14f else 0.55f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.42f
                    )
                )
            }
            // 描边比原来 1dp/0.12 更亮更实，玻璃边界才立得住
            .border(width = 1.2.dp, brush = borderBrush, shape = shape)
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/**
 * 弹窗按钮：玻璃胶囊。
 *
 * <p>不再使用带默认底色块的 TextButton——那层灰底压在玻璃弹窗上就是一块「暗色方块」，
 * 这里只用极淡的主题色胶囊 + 亮描边，取消/确定各一颗，与底栏选中胶囊同款。
 */
@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false
) {
    val scheme = MiuixTheme.colorScheme
    val dark = uiIsDark()
    val shape = RoundedCornerShape(percent = 50)
    val tint = if (emphasized) scheme.primary else scheme.onSurface
    if (currentGlassBackend() == GlassRenderBackend.KYANT) {
        val capsule = RoundedCornerShape(percent = 50)
        val fill = if (emphasized) scheme.primary
        else if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.46f)
        Box(
            modifier
                .clip(capsule)
                .background(fill, capsule)
                .border(
                    1.dp,
                    if (emphasized) Color.White.copy(alpha = 0.30f)
                    else if (dark) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.70f),
                    capsule
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
                color = if (emphasized) scheme.onPrimary else scheme.onBackground
            )
        }
        return
    }
    if (currentGlassBackend() == GlassRenderBackend.NATIVE) {
        Box(
            modifier
                .clip(shape)
                .background(
                    if (emphasized) scheme.primary else scheme.surfaceContainerHigh,
                    shape
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
                color = if (emphasized) scheme.onPrimary else scheme.onSurface
            )
        }
        return
    }
    val fill = tint.copy(alpha = if (emphasized) 0.14f else if (dark) 0.10f else 0.06f)
    val borderBrush = Brush.verticalGradient(
        if (dark) {
            listOf(Color.White.copy(alpha = 0.48f), Color.White.copy(alpha = 0.12f))
        } else {
            listOf(Color.White.copy(alpha = 0.95f), scheme.onSurface.copy(alpha = 0.10f))
        }
    )
    Box(
        modifier
            .clip(shape)
            .background(fill, shape)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.12f else 0.42f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.6f
                    )
                )
            }
            .border(1.dp, borderBrush, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
            color = if (emphasized) scheme.primary else scheme.onBackground
        )
    }
}
