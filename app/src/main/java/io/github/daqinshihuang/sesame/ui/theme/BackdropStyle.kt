package io.github.daqinshihuang.sesame.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp

/** 背景色里的一层色块/柔光：坐标和半径均为屏幕比例，颜色自带透明度，edge 控制边缘清晰度 */
data class BackdropGlow(
    val color: Color,
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val solidTo: Float = 0.58f
)

/**
 * 一套背景色的完整描述：基准色（系统栏/窗口兜底）+ 上下渐变 + 多层大色块。
 * 页面、卡片采样层与悬浮底栏共用同一份描述；大色块的边界让 Kyant 磨砂/透镜有真实层次可折射。
 */
data class BackdropSpec(
    val base: Color,
    val top: Color,
    val bottom: Color,
    val glows: List<BackdropGlow> = emptyList()
) {
    fun draw(scope: DrawScope) {
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || h <= 0f) return
        scope.drawRect(Brush.verticalGradient(listOf(top, bottom), startY = 0f, endY = h))
        val maxDim = maxOf(w, h)
        for (glow in glows) {
            val center = Offset(w * glow.centerX, h * glow.centerY)
            val radius = maxDim * glow.radius
            if (radius <= 0f) continue
            val solid = glow.solidTo.coerceIn(0f, 0.98f)
            val edgeColor = glow.color.copy(alpha = glow.color.alpha * 0.88f)
            scope.drawRect(
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to glow.color,
                        solid to edgeColor,
                        ((solid + 1f) * 0.5f) to glow.color.copy(alpha = glow.color.alpha * 0.42f),
                        1f to Color.Transparent
                    ),
                    center = center,
                    radius = radius
                )
            )
        }
    }
}

/**
 * 内置液态玻璃选择「无」时的主题默认底：不再是完全平面的纯白/纯黑，
 * 而是基于主题表面色叠加极淡的主题色氛围光，让玻璃仍有可折射的层次；经典主题不使用。
 */
fun neutralBackdropSpec(base: Color, accent: Color, dark: Boolean): BackdropSpec {
    val top = lerp(base, Color.White, if (dark) 0.05f else 0.10f)
    val bottom = lerp(base, Color.Black, if (dark) 0.18f else 0.05f)
    return BackdropSpec(
        base = base,
        top = top,
        bottom = bottom,
        glows = listOf(
            BackdropGlow(accent.copy(alpha = if (dark) 0.22f else 0.14f), 0.16f, 0.12f, 0.80f, solidTo = 0.32f),
            BackdropGlow(
                if (dark) Color(0xFF7FB7FF).copy(alpha = 0.16f) else Color(0xFFBFD4F2).copy(alpha = 0.32f),
                0.90f, 0.86f, 0.82f, solidTo = 0.28f
            )
        )
    )
}

/** 在全屏范围绘制指定背景色（含渐变与色块）；用于页面与采样层保持完全一致。 */
fun Modifier.backdropBackground(style: BackdropStyle, dark: Boolean): Modifier {
    val spec = style.spec(dark) ?: return this
    return drawBehind { spec.draw(this) }
}

@Composable
fun BackdropBackgroundBox(
    style: BackdropStyle,
    dark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {}
) {
    Box(modifier.fillMaxSize().backdropBackground(style, dark), content = content)
}

/**
 * 内置主题（经典 / 液态玻璃）可选的页面背景色。
 *
 * 每个背景色都是「低饱和渐变 + 有边界的大色块」的浅/深两套方案，页面底色、卡片采样层与
 * 底栏采样层共用同一套绘制，让玻璃的磨砂、折射与底栏光泽有可衬托的层次。
 * 导入主题自带背景图与配色，不开放这项设置。
 */
enum class BackdropStyle(
    val value: String,
    val label: String,
    val summary: String,
    private val lightSpec: BackdropSpec?,
    private val darkSpec: BackdropSpec?
) {
    NONE(
        value = "none",
        label = "无",
        summary = "沿用主题默认底色",
        lightSpec = null,
        darkSpec = null
    ),
    MIST(
        value = "mist",
        label = "雾青",
        summary = "青绿与天蓝大色块，玻璃折光最自然",
        lightSpec = BackdropSpec(
            base = Color(0xFFE8F3EF),
            top = Color(0xFFF3FBF8),
            bottom = Color(0xFFDCEBF1),
            glows = listOf(
                BackdropGlow(Color(0xB07FD4C1), 0.16f, 0.12f, 0.78f),
                BackdropGlow(Color(0x807FB5F0), 0.94f, 0.20f, 0.74f),
                BackdropGlow(Color(0x66CFE8A8), 0.52f, 0.96f, 0.82f),
                BackdropGlow(Color(0xCC63C7B5), 0.82f, 0.10f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xB876B0F0), 0.12f, 0.58f, 0.32f, solidTo = 0.66f)
            )
        ),
        darkSpec = BackdropSpec(
            base = Color(0xFF0E1A18),
            top = Color(0xFF13241F),
            bottom = Color(0xFF09121A),
            glows = listOf(
                BackdropGlow(Color(0x801FA58C), 0.16f, 0.12f, 0.80f),
                BackdropGlow(Color(0x7A2F6FD0), 0.94f, 0.20f, 0.78f),
                BackdropGlow(Color(0x4D6FA34A), 0.50f, 0.96f, 0.84f),
                BackdropGlow(Color(0xB02CC4A6), 0.82f, 0.10f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA0387BE8), 0.12f, 0.58f, 0.32f, solidTo = 0.66f)
            )
        )
    ),
    DAWN(
        value = "dawn",
        label = "晨曦",
        summary = "暖杏、蜜桃与玫瑰色块，阅读更柔和",
        lightSpec = BackdropSpec(
            base = Color(0xFFFAF0E6),
            top = Color(0xFFFFF8EE),
            bottom = Color(0xFFF7E7E3),
            glows = listOf(
                BackdropGlow(Color(0x99FFB27A), 0.14f, 0.12f, 0.80f),
                BackdropGlow(Color(0x73F28CA6), 0.92f, 0.22f, 0.76f),
                BackdropGlow(Color(0x66FFE08A), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xD0FF9E5C), 0.84f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA8EE7E9A), 0.10f, 0.62f, 0.32f, solidTo = 0.66f)
            )
        ),
        darkSpec = BackdropSpec(
            base = Color(0xFF1A1412),
            top = Color(0xFF261C17),
            bottom = Color(0xFF150F14),
            glows = listOf(
                BackdropGlow(Color(0x85E08A3C), 0.16f, 0.12f, 0.82f),
                BackdropGlow(Color(0x70B04C6C), 0.92f, 0.22f, 0.78f),
                BackdropGlow(Color(0x556E4A8E), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xB8E58C38), 0.84f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0x99C0537A), 0.10f, 0.62f, 0.32f, solidTo = 0.66f)
            )
        )
    ),
    OCEAN(
        value = "ocean",
        label = "深海",
        summary = "冷蓝、靛紫与青色块，玻璃通透感更明显",
        lightSpec = BackdropSpec(
            base = Color(0xFFE6EFFA),
            top = Color(0xFFF0F6FE),
            bottom = Color(0xFFDDE7F6),
            glows = listOf(
                BackdropGlow(Color(0x9263B8F2), 0.14f, 0.14f, 0.80f),
                BackdropGlow(Color(0x807B8CF5), 0.92f, 0.20f, 0.78f),
                BackdropGlow(Color(0x667BE0DE), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xC84FA9F0), 0.82f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA86F7EF0), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        ),
        darkSpec = BackdropSpec(
            base = Color(0xFF0B1523),
            top = Color(0xFF102238),
            bottom = Color(0xFF081120),
            glows = listOf(
                BackdropGlow(Color(0x8A2C7BE5), 0.18f, 0.12f, 0.84f),
                BackdropGlow(Color(0x7A6A55D8), 0.92f, 0.22f, 0.80f),
                BackdropGlow(Color(0x551FA0A8), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xC83A8CFF), 0.84f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA86A5AE8), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        )
    ),
    LAVENDER(
        value = "lavender",
        label = "紫夜",
        summary = "淡紫、粉紫与靛蓝渐变，偏夜间观感",
        lightSpec = BackdropSpec(
            base = Color(0xFFF0EBFA),
            top = Color(0xFFF8F3FF),
            bottom = Color(0xFFE8E3F6),
            glows = listOf(
                BackdropGlow(Color(0x90B49AF2), 0.14f, 0.14f, 0.80f),
                BackdropGlow(Color(0x70F29FCA), 0.92f, 0.22f, 0.78f),
                BackdropGlow(Color(0x669AA8F5), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xC8A688F0), 0.82f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA8EC92C2), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        ),
        darkSpec = BackdropSpec(
            base = Color(0xFF161222),
            top = Color(0xFF231B36),
            bottom = Color(0xFF100D1C),
            glows = listOf(
                BackdropGlow(Color(0x8A8B5CF6), 0.18f, 0.14f, 0.84f),
                BackdropGlow(Color(0x70C0569A), 0.92f, 0.24f, 0.78f),
                BackdropGlow(Color(0x665560D8), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xC0A175FF), 0.82f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA8D06AAE), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        )
    ),
    STONE(
        value = "stone",
        label = "素灰",
        summary = "冷灰与暖沙中性色块，最接近原生",
        lightSpec = BackdropSpec(
            base = Color(0xFFEEF0F3),
            top = Color(0xFFF7F8FA),
            bottom = Color(0xFFE2E5E9),
            glows = listOf(
                BackdropGlow(Color(0x99C2CAD5), 0.18f, 0.14f, 0.82f),
                BackdropGlow(Color(0x66DCD2C4), 0.90f, 0.24f, 0.78f),
                BackdropGlow(Color(0x59D5DCE6), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xC8B4BECC), 0.82f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0xA8D5C8B6), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        ),
        darkSpec = BackdropSpec(
            base = Color(0xFF141618),
            top = Color(0xFF1F2226),
            bottom = Color(0xFF0D0F11),
            glows = listOf(
                BackdropGlow(Color(0x7A566170), 0.18f, 0.14f, 0.84f),
                BackdropGlow(Color(0x596B6258), 0.90f, 0.24f, 0.80f),
                BackdropGlow(Color(0x5C3F4B5A), 0.54f, 0.96f, 0.82f),
                BackdropGlow(Color(0xA8707E92), 0.82f, 0.12f, 0.30f, solidTo = 0.70f),
                BackdropGlow(Color(0x90877C70), 0.10f, 0.60f, 0.32f, solidTo = 0.66f)
            )
        )
    );

    /** 经典主题配套的实色表面色（不透明，按背景色取色调，避免纯白/纯黑盖住背景语义） */
    fun surface(dark: Boolean): Color = when (this) {
        NONE -> Color.Unspecified
        MIST -> if (dark) Color(0xFF1C2D28) else Color(0xFFD8EFE7)
        DAWN -> if (dark) Color(0xFF2C2018) else Color(0xFFF7E2D0)
        OCEAN -> if (dark) Color(0xFF162638) else Color(0xFFD9E8F9)
        LAVENDER -> if (dark) Color(0xFF221B32) else Color(0xFFE7DFF7)
        STONE -> if (dark) Color(0xFF22262A) else Color(0xFFE5E9ED)
    }

    fun surfaceHigh(dark: Boolean): Color {
        val base = surface(dark)
        if (base == Color.Unspecified) return base
        return lerp(base, Color.White, if (dark) 0.09f else 0.22f)
    }

    /**
     * 卡片/底栏共用页面背景色：本身只叠一层中性半透明薄幕，让根层渐变直接透进卡片，
     * 不另起一套独立底色；弹窗/下拉框仍用不透明的 [surface] 保证可读。
     */
    fun cardOverlay(dark: Boolean): Color =
        if (this == NONE) Color.Unspecified
        else if (dark) Color.Black.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.26f)

    /** 与背景色配套的主强调色（经典主题使用，避免动态取色与背景色打架） */
    fun accent(dark: Boolean): Color = when (this) {
        NONE -> Color.Unspecified
        MIST -> if (dark) Color(0xFF6FD4BF) else Color(0xFF177A6A)
        DAWN -> if (dark) Color(0xFFF2A86A) else Color(0xFFB4531A)
        OCEAN -> if (dark) Color(0xFF7FAEF2) else Color(0xFF245FBF)
        LAVENDER -> if (dark) Color(0xFFB79AF2) else Color(0xFF6B46C2)
        STONE -> if (dark) Color(0xFFAEB7C2) else Color(0xFF4B5563)
    }

    fun onAccent(dark: Boolean): Color =
        if (dark) Color(0xFF0B1512) else Color.White

    /** 当前明暗模式下实际生效的背景方案；「无」返回 null，表示不改页面背景 */
    fun spec(dark: Boolean): BackdropSpec? = if (this == NONE) null else if (dark) darkSpec else lightSpec

    /** 当前明暗模式下的基准色；「无」返回 null，表示沿用主题默认底色 */
    fun color(dark: Boolean): Color? = spec(dark)?.base

    companion object {
        fun settingOptions(): List<ThemeSettingOption> =
            entries.map { ThemeSettingOption(it.value, it.label, it.summary) }

        fun fromValue(value: String?): BackdropStyle =
            entries.firstOrNull { it.value.equals(value?.trim(), ignoreCase = true) } ?: NONE
    }
}
