package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.ui.glass.DropletApi33
import io.github.daqinshihuang.sesame.ui.glass.DropletBarState
import io.github.daqinshihuang.sesame.ui.glass.GlassCornerRadii
import io.github.daqinshihuang.sesame.ui.glass.GlassSpringSpec
import io.github.daqinshihuang.sesame.ui.glass.GlassSupport
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 液态玻璃（自研，观感与交互参照 c001apk）。
 *
 * Miuix 稳定版（0.9.4）没有 glass 模块，官方 `Modifier.glassPanel` 只存在于 0.9.5 预发布版且会
 * 把 Compose foundation 拉到 RC。这里用 Compose 原生能力实现截图中的观感：
 *
 * - 悬浮胶囊底栏：底栏形状内**真实采样并模糊身后内容**（backdrop blur），而非只加半透明白；
 * - 选中项液态胶囊 + 拖拽滑动切换：参照 c001apk `LiquidNavigationBar`（其公开版为 Flutter
 *   `BackdropFilter` + 半透明着色 + 选中项 `primaryContainer` 胶囊 + 拖拽手势，本仓库移植为 Compose 实现）；
 * - 卡片：半透明渐变 + 渐变描边 + 顶部柔光，不再做 3D 倾斜；
 * - Android 12（API 31）以下或无法创建 RenderEffect 时，静默降级为普通半透明圆角背景。
 */
/**
 * 液态玻璃档位。纯 Compose 分级，不引入第三方玻璃库：
 * - [STANDARD] 不依赖 RenderEffect，所有系统版本都能得到半透明 + 描边 + 柔光；
 * - [ENHANCED] 才额外为底栏采样真实背景做模糊，设备不支持时自动按标准渲染。
 */
enum class GlassLevel(val code: Int, val label: String, val summary: String) {
    OFF(0, "关闭", "卡片与底栏使用不透明纯色"),
    STANDARD(1, "标准", "半透明渐变、描边与顶部柔光，所有系统版本可用"),
    ENHANCED(2, "增强", "标准效果 + 底栏真实背景模糊（Android 12+）");

    companion object {
        fun fromCode(code: Int): GlassLevel = entries.firstOrNull { it.code == code } ?: ENHANCED
    }
}

/** 玻璃折射强度：仅真玻璃（API 33+ 增强档）生效，对应 refractionHeight/refractionAmount 的 dp 值 */
enum class GlassRefraction(val code: Int, val dp: Int, val label: String) {
    WEAK(0, 16, "弱"),
    MEDIUM(1, 24, "中"),
    STRONG(2, 32, "强");

    companion object {
        fun fromCode(code: Int): GlassRefraction = entries.firstOrNull { it.code == code } ?: MEDIUM
    }
}

/** 某一档位的视觉参数；卡片与底栏共用同一套来源，避免不同页面观感漂移 */
internal data class GlassSpec(
    val surfaceTop: Float,
    val surfaceBottom: Float,
    val borderStrong: Float,
    val borderWeak: Float,
    val highlight: Float,
    val blurRadius: Float?
)

/** 卡片圆角：全项目统一，改这一处即可全局对齐 */
val GlassCardShape = RoundedCornerShape(24.dp)

object LiquidGlass {

    private const val PREFS_NAME = "sesame_f_ui_state"
    private const val KEY_LEVEL = "liquid_glass_level"
    private const val KEY_REFRACTION = "liquid_glass_refraction"
    /** 旧版布尔开关，仅用于迁移，不再写入 */
    private const val KEY_ENABLED = "liquid_glass_enabled"
    private const val KEY_MONET = "monet_enabled"
    private const val KEY_FLOATING_NAV = "floating_nav_enabled"

    private var loaded = false

    /** 液态玻璃档位；默认增强，读取本地偏好后覆盖 */
    var level by mutableStateOf(GlassLevel.ENHANCED)
        private set

    /** 玻璃折射强度；默认中档，读取本地偏好后覆盖 */
    var refraction by mutableStateOf(GlassRefraction.MEDIUM)
        private set

    /** 实际生效档位：设备不支持 RenderEffect 时，增强档自动降为标准档 */
    val effectiveLevel: GlassLevel
        get() = when {
            level == GlassLevel.OFF -> GlassLevel.OFF
            level == GlassLevel.ENHANCED && !supported -> GlassLevel.STANDARD
            else -> level
        }

    /** 是否有任何玻璃效果（非关闭档） */
    val glassActive: Boolean
        get() = effectiveLevel != GlassLevel.OFF

    /** Monet 动态取色；默认开启（Android 12 以下无效） */
    var monetEnabled by mutableStateOf(true)
        private set

    /** 悬浮分页底栏；默认开启 */
    var floatingNavEnabled by mutableStateOf(true)
        private set

    /** 设备是否支持玻璃效果（API 31+ 且能创建 RenderEffect） */
    val supported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Api31.canBlur()
    }

    /** 设备是否支持 Monet 动态取色（Android 12+） */
    val monetSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        level = if (sp.contains(KEY_LEVEL)) {
            GlassLevel.fromCode(sp.getInt(KEY_LEVEL, GlassLevel.ENHANCED.code))
        } else {
            // 旧版只有开/关：开 → 增强档（低版本会自动降为标准），关 → 关闭档
            val migrated = if (sp.getBoolean(KEY_ENABLED, true)) GlassLevel.ENHANCED else GlassLevel.OFF
            sp.edit().putInt(KEY_LEVEL, migrated.code).apply()
            migrated
        }
        monetEnabled = sp.getBoolean(KEY_MONET, true)
        refraction = GlassRefraction.fromCode(sp.getInt(KEY_REFRACTION, GlassRefraction.MEDIUM.code))
        floatingNavEnabled = sp.getBoolean(KEY_FLOATING_NAV, true)
        loaded = true
    }

    fun setLevel(context: Context, value: GlassLevel) {
        level = value
        loaded = true
        prefs(context).edit().putInt(KEY_LEVEL, value.code).apply()
    }

    fun setRefraction(context: Context, value: GlassRefraction) {
        refraction = value
        loaded = true
        prefs(context).edit().putInt(KEY_REFRACTION, value.code).apply()
    }

    fun setMonetEnabled(context: Context, value: Boolean) {
        monetEnabled = value
        loaded = true
        prefs(context).edit().putBoolean(KEY_MONET, value).apply()
    }

    fun setFloatingNavEnabled(context: Context, value: Boolean) {
        floatingNavEnabled = value
        loaded = true
        prefs(context).edit().putBoolean(KEY_FLOATING_NAV, value).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 磨砂玻璃表面色。浅色主题用近白冷调（比纯白页面略冷一点点，足够让玻璃边界被高光/描边/
     * 阴影勾勒出来，又不会把卡片压成灰面板），深色主题用深灰。所有卡片/底栏的玻璃填充都基于
     * 这个颜色，而不是 scheme.surface。
     */
    internal fun glassSurface(dark: Boolean): Color =
        if (dark) Color(0xFF1C1D21) else Color(0xFFEFF2F6)

    /**
     * 不透明磨砂玻璃底色（专用于卡片填充）。
     *
     * 为什么必须不透明：卡片用 `.shadow(clip=false)` 把投影画在卡片**背后**，若卡片填充是
     * 半透明的，投影的暗部就会透过填充渗进卡片中心，形成暗块、并在边缘晕成水平色带——
     * 这正是前几版挥之不去的「中间色块/条纹」的真凶（alpha 越低越明显，v1.5.8 最重）。
     * 卡片背后是纯白页面、没有任何内容需要透出，所以不透明不损失视觉效果；
     * 玻璃感完全交给：不透明磨砂底 + 顶部柔光 + 亮边 rim + 柔和投影（与底栏同思路，
     * 底栏因有不透明模糊底垫底，从未出现 banding）。浅色取比 glassSurface 更亮的冷白，避免发灰。
     */
    internal fun glassFill(dark: Boolean): Color =
        if (dark) Color(0xFF202126) else Color(0xFFF7FAFD)

    /** 卡片参数：标准/增强只差模糊，描边保持一致。
     *  surfaceTop/surfaceBottom 故意取相等 → 列表行用的 liquidGlassCardBrush 为纯色，
     *  不走任何渐变，避免设备 GPU 上的渐变条带(banding)；描边参数(border*)与 GlassCardColumn 共用。
     *  （GlassCardColumn 卡片本身也只用纯色透底填充 + 亮边描边 + 投影，不叠加内部渐变。） */
    internal fun cardSpec(level: GlassLevel): GlassSpec = when (level) {
        GlassLevel.OFF -> GlassSpec(0.96f, 0.96f, 0f, 0f, 0f, null)
        GlassLevel.STANDARD -> GlassSpec(0.34f, 0.34f, 0.98f, 0.50f, 0.32f, null)
        GlassLevel.ENHANCED -> GlassSpec(0.36f, 0.36f, 1.00f, 0.55f, 0.34f, 30f)
    }

    /**
     * 底栏表面色会画在页面快照「之上」：既保留透视，又提供足够的亮度和白色反射。
     */
    internal fun navSpec(level: GlassLevel): GlassSpec = when (level) {
        GlassLevel.OFF -> GlassSpec(0.96f, 0.96f, 0f, 0f, 0f, null)
        // 表面色罩只画一遍（见 FloatingGlassNavBar），因此这里把 surfaceTop/Bottom 压到最低，
        // 让身后滚动内容几乎原样透出；玻璃质感完全交给磨砂、白色描边与顶部镜面高光。
        GlassLevel.STANDARD -> GlassSpec(0.12f, 0.06f, 0.85f, 0.30f, 0.55f, 30f)
        GlassLevel.ENHANCED -> GlassSpec(0.06f, 0.03f, 1.00f, 0.42f, 0.72f, 30f)
    }

    /** 仅在支持时返回模糊效果；调用方需判空 */
    internal fun blurEffect(radius: Float): ComposeRenderEffect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supported) {
            runCatching { Api31.blur(radius) }.getOrNull()
        } else {
            null
        }

    /** 独立持有 API 31 调用，避免低版本加载类时解析 RenderEffect */
    private object Api31 {
        @RequiresApi(Build.VERSION_CODES.S)
        fun canBlur(): Boolean = runCatching {
            RenderEffect.createBlurEffect(1f, 1f, Shader.TileMode.CLAMP)
        }.isSuccess

        @RequiresApi(Build.VERSION_CODES.S)
        fun blur(radius: Float): ComposeRenderEffect =
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP).asComposeRenderEffect()
    }
}

/**
 * 统一的卡片容器。所有页面经由 [CardColumn] 走到这里，因此开关一处生效、全局一致。
 */
@Composable
fun GlassCardColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }

    val glass = LiquidGlass.effectiveLevel != GlassLevel.OFF
    val spec = LiquidGlass.cardSpec(LiquidGlass.effectiveLevel)
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.35f
    val shape = remember { GlassCardShape }
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (glass) 26.dp else 4.dp,
                shape = shape,
                clip = false,
                ambientColor = if (dark) Color(0x1C000000) else Color(0x16000000),
                spotColor = if (dark) Color(0x32000000) else Color(0x28000000)
            )
            .clip(shape)
            .drawBehind {
                // 全部用 drawRoundRect 贴合圆角绘制，渐变采样与圆角一致 → 四角明暗统一。
                // 所有层叠在不透明底上，无投影渗漏、无 banding。
                val radius = with(density) { 24.dp.toPx() }
                val corner = CornerRadius(radius)
                if (glass) {
                    // 1) 主体不透明凸透填充：上下对称、中心最白最透 → 透亮 + 微膨胀。
                    drawRoundRect(
                        brush = if (dark) {
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFF26282F),
                                    Color(0xFF33363E),
                                    Color(0xFF26282F)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFFF2F6FB),
                                    Color.White,
                                    Color(0xFFF2F6FB)
                                )
                            )
                        },
                        cornerRadius = corner
                    )
                    // 2) 顶部镜面高光：凸面受光，强化透亮。
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (dark) 0.25f else 0.65f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.5f
                        ),
                        cornerRadius = corner
                    )
                    // 3) 底部内阴影：暗示玻璃厚度。
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = if (dark) 0.22f else 0.06f)
                            ),
                            startY = size.height * 0.5f,
                            endY = size.height
                        ),
                        cornerRadius = corner
                    )
                    // 4) 内边缘折射高光：玻璃质感关键，一圈细亮边模拟边缘折射。
                    val inset = with(density) { 1.2.dp.toPx() }
                    val strokeW = with(density) { 1.dp.toPx() }
                    drawRoundRect(
                        brush = SolidColor(Color.White.copy(alpha = if (dark) 0.35f else 0.5f)),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2f, size.height - inset * 2f),
                        cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
                        style = Stroke(strokeW)
                    )
                    // 5) 外描边：上下对称亮边，中间冷灰勾界。
                    drawRoundRect(
                        brush = if (dark) {
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = spec.borderStrong),
                                    Color.White.copy(alpha = spec.borderWeak),
                                    Color.White.copy(alpha = spec.borderStrong * 0.8f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = spec.borderStrong),
                                    Color(0xFFC8CFDC).copy(alpha = spec.borderWeak),
                                    Color.White.copy(alpha = spec.borderStrong * 0.85f)
                                )
                            )
                        },
                        topLeft = Offset(strokeW / 2f, strokeW / 2f),
                        size = Size(size.width - strokeW, size.height - strokeW),
                        cornerRadius = CornerRadius((radius - strokeW / 2f).coerceAtLeast(0f)),
                        style = Stroke(strokeW)
                    )
                } else {
                    drawRoundRect(brush = SolidColor(scheme.surface), cornerRadius = corner)
                    val strokeW = with(density) { 1.dp.toPx() }
                    drawRoundRect(
                        brush = SolidColor(scheme.surfaceContainer.copy(alpha = 0.6f)),
                        topLeft = Offset(strokeW / 2f, strokeW / 2f),
                        size = Size(size.width - strokeW, size.height - strokeW),
                        cornerRadius = CornerRadius((radius - strokeW / 2f).coerceAtLeast(0f)),
                        style = Stroke(strokeW)
                    )
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** 底栏的一个条目 */
data class GlassNavItem(
    val icon: ImageVector,
    val label: String
)

/**
 * 沉浸式液玻面板：在自身形状内绘制身后内容快照并加磨砂，叠加半透明表面色与顶部高光。
 * 用于顶栏/搜索栏等"内容从下方穿过"的区域。[backdrop] 为 null 或玻璃关闭时降级为不透明表面色。
 */
@Composable
fun GlassSurface(
    backdrop: GraphicsLayer?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    val scheme = MiuixTheme.colorScheme
    val level = LiquidGlass.effectiveLevel
    val glass = level != GlassLevel.OFF && backdrop != null
    val darkGlass = scheme.surface.luminance() < 0.35f
    val glassBase = LiquidGlass.glassSurface(darkGlass)
    val blur = remember(level, darkGlass) {
        if (glass) LiquidGlass.blurEffect(if (darkGlass) 42f else 55f) else null
    }
    var offsetInParent by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .onGloballyPositioned { offsetInParent = it.positionInParent() }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        glassBase.copy(alpha = if (glass) 0.32f else 0.97f),
                        glassBase.copy(alpha = if (glass) 0.44f else 0.97f)
                    )
                )
            )
    ) {
        if (backdrop != null && blur != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { renderEffect = blur }
                    .drawBehind {
                        translate(-offsetInParent.x, -offsetInParent.y) {
                            drawLayer(backdrop)
                        }
                    }
            )
        }
        if (glass) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(Color.White.copy(alpha = if (darkGlass) 0.01f else 0.06f))
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (darkGlass) 0.18f else 0.58f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.72f
                            )
                        )
                    }
            )
        }
        content()
    }
}

/**
 * 悬浮液态玻璃底栏。
 *
 * [backdrop] 是页面内容录制出的图层：底栏在自己形状内把这张「身后的截图」绘制出来并加模糊，
 * 于是滚动内容经过底栏下方时会出现真实磨砂效果（截图中底栏里的文字虚影）。
 *
 * 模糊不可用（低版本 / 设备不支持）时只保留半透明背景，不报错。
 */
@Composable
fun FloatingGlassNavBar(
    backdrop: GraphicsLayer?,
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }

    val scheme = MiuixTheme.colorScheme
    val level = LiquidGlass.effectiveLevel
    val glass = level != GlassLevel.OFF
    val darkGlass = scheme.surface.luminance() < 0.35f
    val glassBase = LiquidGlass.glassSurface(darkGlass)
    val shape = remember { RoundedCornerShape(percent = 50) }
    val barBlur = remember(level, darkGlass) {
        if (glass) LiquidGlass.blurEffect(if (darkGlass) 26f else 34f) else null
    }
    val density = LocalDensity.current

    // 整条底栏是悬浮玻璃胶囊；选中项胶囊再叠加一层更亮的凸起液玻。
    val canRefract = level == GlassLevel.ENHANCED && GlassSupport.canRefract

    // 底栏相对父容器（被录制的那个 Box）的偏移，用于把内容快照对齐到底栏位置
    var offsetInParent by remember { mutableStateOf(Offset.Zero) }

    // 单一液滴状态提升到外层，便于「整条底栏随按压一起膨胀」
    val dropletState = remember(items.size) { DropletBarState(items.size) }
    val dropletScope = rememberCoroutineScope()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { coords ->
                offsetInParent = coords.positionInParent()
            }
            .shadow(
                elevation = if (glass) 26.dp else 6.dp,
                shape = shape,
                clip = false,
                ambientColor = if (darkGlass) Color(0x1E000000) else Color(0x1A000000),
                spotColor = if (darkGlass) Color(0x38000000) else Color(0x2E000000)
            )
            // 按压/滑动时整栏做轻微跟随膨胀（约 2%），选中胶囊再放大得更多，
            // 两层反馈叠加，既有「整条底栏呼吸」的手感，液滴本体依然是焦点。
            .graphicsLayer {
                val s = 1f + (dropletState.scaleX - 1f) * 0.22f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        if (glass) Color.White.copy(alpha = 0.24f) else glassBase.copy(alpha = 0.96f),
                        if (glass) glassBase.copy(alpha = 0.14f) else glassBase.copy(alpha = 0.96f)
                    )
                )
            )
            // 描边不放在 modifier 链里：否则会画在磨砂层下方被模糊吃掉，整条胶囊失去边界。
            // 改在内容区最后画一遍，保证它压在所有玻璃层之上。
    ) {
        // 绘制顺序（自底向上）：磨砂背景 → 灰玻璃着色 → 顶部镜面高光 → 选中胶囊 → 整栏描边 → 图标。
        // 磨砂需要 backdrop+blur；着色/高光只要玻璃开着就画，保证任何设备上底栏都可见。
        if (glass && backdrop != null && barBlur != null) {
            // 1) 真实采样并模糊身后内容
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { renderEffect = barBlur }
                    .drawBehind {
                        translate(-offsetInParent.x, -offsetInParent.y) {
                            drawLayer(backdrop)
                        }
                    }
            )
        }
        if (glass) {
            // 2) 薄玻璃着色：近白冷调罩一层薄霜，让身后模糊内容透出又不失面板实体
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            Brush.verticalGradient(
                                listOf(
                                    if (darkGlass) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.22f),
                                    if (darkGlass) Color.White.copy(alpha = 0.06f) else glassBase.copy(alpha = 0.15f)
                                )
                            )
                        )
                    }
            )
            // 3) 顶部漫反射柔光：铺满整栏高度、平缓渐隐，避免在短底栏上截出亮带
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (darkGlass) 0.22f else 0.72f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height
                            )
                        )
                    }
            )
        }

        // 选中项在整条胶囊之上再叠一颗更亮的凸起液玻。
        var rowSize by remember { mutableStateOf(IntSize.Zero) }
        var rowPosInBar by remember { mutableStateOf(Offset.Zero) }
        var dragIndex by remember { mutableStateOf<Int?>(null) }
        val activeIndex = dragIndex ?: selectedIndex

        // 外部选中变化驱动液滴：首帧吸附，之后动画；拖动中忽略，避免被页面切换拽走
        LaunchedEffect(Unit) { dropletState.snapToIndex(dropletScope, selectedIndex) }
        LaunchedEffect(selectedIndex) { dropletState.animateToIndex(dropletScope, selectedIndex) }

        // 同一颗胶囊负责静止、按压和滑动：没有静止胶囊 / 活动液滴两套绘制互相接管。
        // 图标始终在上方 crisp 绘制，胶囊只负责页面透镜与玻璃高光。
        if (rowSize.width > 0) {
            DropletOverlay(
                state = dropletState,
                tabCount = items.size,
                rowSize = rowSize,
                rowPosInBar = rowPosInBar,
                shape = shape,
                glass = glass,
                capsuleAlpha = if (level == GlassLevel.ENHANCED) 1f else 0.7f,
                accent = scheme.primary,
                surfaceTint = scheme.surface,
                backdrop = if (glass) backdrop else null,
                navOffsetInBackdrop = offsetInParent,
                canRefract = canRefract,
            )
        }

        // 4) 整栏描边：画在所有玻璃层之上，边界才清晰
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val strokeW = with(density) { 1.dp.toPx() }
                    val radius = (minOf(size.width, size.height) - strokeW) * 0.5f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            if (glass) {
                                listOf(
                                    Color.White.copy(alpha = if (darkGlass) 0.55f else 0.94f),
                                    Color.White.copy(alpha = if (darkGlass) 0.14f else 0.32f)
                                )
                            } else {
                                listOf(
                                    scheme.surfaceContainer.copy(alpha = 0.9f),
                                    scheme.surfaceContainer.copy(alpha = 0.9f)
                                )
                            }
                        ),
                        topLeft = Offset(strokeW / 2f, strokeW / 2f),
                        size = Size(size.width - strokeW, size.height - strokeW),
                        cornerRadius = CornerRadius(radius),
                        style = Stroke(strokeW)
                    )
                }
        )

        // tab 行：真实图标 crisp 绘制，不做离屏录制
        Row(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { rowPosInBar = it.positionInParent() }
                .onSizeChanged { rowSize = it }
                .then(
                    // 单一手势源：tap 与 horizontal drag 统一处理，彻底消除两套手势抢事件的顿挫
                    if (rowSize.width > 0) {
                        Modifier.pointerInput(items.size, rowSize.width) {
                            // 该 Compose 发行版未公开 awaitEachGesture / awaitFirstDown，
                            // 用「每手势一个新 AwaitPointerEventScope」等价实现，单一手势源
                            // 统一处理 tap 与 horizontal drag，根除两套手势抢事件的顿挫。
                            while (true) {
                                awaitPointerEventScope {
                                    val tabWidth = rowSize.width.toFloat() / items.size
                                    val touchSlop = viewConfiguration.touchSlop
                                    // scope 内首个事件即按下指针
                                    val down = awaitPointerEvent().changes.firstOrNull()
                                        ?: return@awaitPointerEventScope
                                    if (!down.pressed) return@awaitPointerEventScope
                                    val downX = down.position.x
                                    val downY = down.position.y
                                    val downIndex = (downX / tabWidth)
                                        .toInt().coerceIn(0, items.size - 1)
                                    dropletState.onPress(dropletScope, downIndex)
                                    var dragging = false
                                    var lastX = downX
                                    var lastT = down.uptimeMillis
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        if (event.type == PointerEventType.Move) {
                                            val x = change.position.x
                                            val dx = x - downX
                                            val dy = change.position.y - downY
                                            if (!dragging) {
                                                when {
                                                    abs(dx) > touchSlop && abs(dx) > abs(dy) -> {
                                                        dragging = true
                                                    }
                                                    abs(dy) > touchSlop -> {
                                                        // 纵向交给页面滚动，不抢占、不切页
                                                        dropletState.onReleaseTap(dropletScope)
                                                        return@awaitPointerEventScope
                                                    }
                                                }
                                            }
                                            if (dragging) {
                                                change.consume()
                                                val value = downIndex + (x - downX) / tabWidth
                                                val now = change.uptimeMillis
                                                val dt = (now - lastT) / 1000f
                                                val vel = if (dt > 0f) ((x - lastX) / tabWidth) / dt else 0f
                                                lastX = x
                                                lastT = now
                                                dragIndex = value.roundToInt()
                                                    .coerceIn(0, items.size - 1)
                                                dropletState.onDrag(
                                                    dropletScope, value,
                                                    vel
                                                )
                                            }
                                        } else {
                                            // Release / Cancel：结束本次手势
                                            if (dragging) {
                                                val nearest = (dragIndex
                                                    ?: dropletState.position.roundToInt())
                                                    .coerceIn(0, items.size - 1)
                                                val settle = dropletState.onReleaseToIndex(dropletScope, nearest)
                                                dragIndex = null
                                                if (settle != selectedIndex) {
                                                    dropletState.markGestureSelection(settle)
                                                }
                                                onSelect(settle)
                                            } else {
                                                dragIndex = null
                                                dropletState.onReleaseTap(dropletScope)
                                                if (downIndex != selectedIndex) {
                                                    dropletState.markGestureSelection(downIndex)
                                                }
                                                onSelect(downIndex)
                                            }
                                            return@awaitPointerEventScope
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == activeIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 7.dp)
                ) {
                    Column(
                        modifier = Modifier.matchParentSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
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
}

/**
 * 唯一选中胶囊：静止、按压与拖拽始终由这里绘制。
 *
 * 静止时画清晰的页面透镜与玻璃膜，不附加 shader；按压后才启用低模糊折射。
 */
@Composable
private fun DropletOverlay(
    state: DropletBarState,
    tabCount: Int,
    rowSize: IntSize,
    rowPosInBar: Offset,
    shape: RoundedCornerShape,
    glass: Boolean,
    capsuleAlpha: Float,
    accent: Color,
    surfaceTint: Color,
    backdrop: GraphicsLayer?,
    navOffsetInBackdrop: Offset,
    canRefract: Boolean,
) {
    val density = LocalDensity.current
    val darkGlass = surfaceTint.luminance() < 0.35f
    val highlightFactor = if (darkGlass) 0.35f else 1f
    val borderFactor = if (darkGlass) 0.6f else 1f
    val tabWidth = if (tabCount > 0) rowSize.width.toFloat() / tabCount else 0f
    val hInset = with(density) { GlassSpringSpec.CAPSULE_H_INSET_DP.dp.toPx() }
    val vInset = with(density) { GlassSpringSpec.CAPSULE_V_INSET_DP.dp.toPx() }
    val dropletW = tabWidth - hInset * 2f
    val dropletH = rowSize.height.toFloat() - vInset * 2f
    val lensShape = shape
    // 胶囊与整条底栏使用同一档磨砂，避免按压时胶囊内出现一块更清晰的异物。
    val lensBlur = remember { LiquidGlass.blurEffect(55f) }
    val effects = remember(dropletW, dropletH, canRefract) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            !canRefract || dropletW <= 0f || dropletH <= 0f) {
            null
        } else {
            runCatching {
                val r = minOf(dropletW, dropletH) * 0.5f
                DropletApi33.buildEffect(
                    widthPx = dropletW,
                    heightPx = dropletH,
                    cornerRadii = GlassCornerRadii(r, r, r, r),
                    refractionHeightPx = with(density) { 12.dp.toPx() },
                    blurRadiusPx = with(density) { 2.dp.toPx() },
                    innerShadowBlurPx = 0f,
                )
            }.getOrNull()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .shadow(
                    elevation = 20.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = if (darkGlass) Color(0x14000000) else Color(0x22000000),
                    spotColor = if (darkGlass) Color(0x24000000) else Color(0x42000000)
                )
                .graphicsLayer {
                    val centerX = rowPosInBar.x + tabWidth * (state.position + 0.5f)
                    val centerY = rowPosInBar.y + rowSize.height / 2f
                    translationX = centerX - dropletW / 2f
                    translationY = centerY - dropletH / 2f
                    scaleX = state.scaleX * (1f + state.stretch)
                    scaleY = state.scaleY * (1f - abs(state.stretch) * 0.5f)
                    this.shape = lensShape
                    clip = true
                    val eff = effects
                    if (state.progress > 0f && eff != null) {
                        eff.update(
                            state.progress,
                            abs(state.stretch) / GlassSpringSpec.STRETCH_LIMIT
                        )
                        renderEffect = eff.renderEffect
                    } else {
                        // 静止/滑动时同样磨砂，弱化背后文字，和整条底栏保持一致
                        renderEffect = lensBlur
                    }
                }
                .size(
                    with(density) { dropletW.toDp() },
                    with(density) { dropletH.toDp() }
                )
                .drawBehind {
                    val p = state.progress
                    val centerX = rowPosInBar.x + tabWidth * (state.position + 0.5f)
                    val centerY = rowPosInBar.y + rowSize.height / 2f
                    val left = centerX - dropletW / 2f
                    val top = centerY - dropletH / 2f

                    // 静止也是同一颗清晰透镜；按下后仅由 graphicsLayer 增加折射，不切换组件。
                    if (backdrop != null) {
                        translate(
                            -(navOffsetInBackdrop.x + left),
                            -(navOffsetInBackdrop.y + top)
                        ) { drawLayer(backdrop) }
                    } else {
                        drawRect(surfaceTint.copy(alpha = if (glass) 0.16f else 0.12f * capsuleAlpha))
                    }

                    // 静止玻璃膜持续存在，避免按压开始 / 结束时闪变或出现第二颗胶囊。
                    // 比整条底栏更亮的白玻璃 + 一抹主题色，叠出「凸起、发亮」的选中态（控制亮度避免发糊）。
                    drawRect(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = (if (darkGlass) 0.42f else 1.00f) * capsuleAlpha * highlightFactor),
                                accent.copy(alpha = 0.06f * capsuleAlpha),
                                Color.White.copy(alpha = (if (darkGlass) 0.22f else 0.90f) * capsuleAlpha * highlightFactor)
                            )
                        )
                    )
                    if (glass && p > 0f) {
                        drawRect(surfaceTint.copy(alpha = 0.10f * p))
                        drawRect(Color.White.copy(alpha = 0.16f * p * highlightFactor))
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.36f * p * highlightFactor),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.55f
                            )
                        )
                    }

                    val strokeW = with(density) { 1.dp.toPx() }
                    val radius = (minOf(size.width, size.height) - strokeW) * 0.5f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 1.0f * capsuleAlpha * borderFactor),
                                Color.White.copy(alpha = (0.12f + 0.12f * p) * capsuleAlpha * borderFactor)
                            )
                        ),
                        topLeft = Offset(strokeW / 2f, strokeW / 2f),
                        size = Size(size.width - strokeW, size.height - strokeW),
                        cornerRadius = CornerRadius(radius),
                        style = Stroke(strokeW)
                    )
                }
        )
    }
}

/**
 * 列表项 / 正文卡片的玻璃底色。
 *
 * 这类卡片数量多（日志、好友统计、条款条目），逐张做模糊开销过大，因此只跟随开关取色：
 * 开启时为半透明渐变，关闭时为原本的 surfaceContainer。
 */
@Composable
fun liquidGlassCardBrush(): Brush {
    val context = LocalContext.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    val level = LiquidGlass.effectiveLevel
    val glass = level != GlassLevel.OFF
    val spec = LiquidGlass.cardSpec(level)
    val scheme = MiuixTheme.colorScheme
    return remember(level, scheme) {
        val dark = scheme.surface.luminance() < 0.35f
        val glassBase = LiquidGlass.glassSurface(dark)
        if (glass) {
            Brush.verticalGradient(
                listOf(
                    glassBase.copy(alpha = spec.surfaceTop),
                    glassBase.copy(alpha = spec.surfaceBottom)
                )
            )
        } else {
            Brush.verticalGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer))
        }
    }
}

/**
 * 配置页里展开弹出的输入框统一取色：与页面同色调的中性玻璃底，
 * 不再使用 Miuix 默认的 secondaryContainer（亮色下会出现的淡紫块）。
 */
@Composable
internal fun liquidTextFieldColors(): TextFieldColors {
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.35f
    val fill = scheme.onSurface
        .copy(alpha = if (dark) 0.06f else 0.015f)
        .compositeOver(scheme.surface)
    return TextFieldDefaults.textFieldColors(
        backgroundColor = fill,
        labelColor = scheme.onSurfaceVariantSummary,
        borderColor = scheme.primary
    )
}

/**
 * 顶部搜索栏的液态玻璃外观。
 *
 * 输入区使用 BasicTextField，玻璃底色、镜面高光与描边全部由同一个圆角容器绘制，
 * 避免 Miuix TextField 自绘 squircle 与外层圆角叠加产生内嵌色块。
 */
@Composable
fun LiquidGlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.35f
    val shape = remember { RoundedCornerShape(16.dp) }
    // 与配置页搜索框完全一致：使用不透明玻璃基底，避免叠在玻璃头上时透出内层色块。
    val fill = scheme.onSurface
        .copy(alpha = if (dark) 0.06f else 0.015f)
        .compositeOver(scheme.surface)
    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = if (dark) Color(0x12000000) else Color(0x16000000),
                spotColor = if (dark) Color(0x20000000) else Color(0x22000000)
            )
            .clip(shape)
            .background(fill, shape)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.10f else 0.24f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.55f
                    )
                )
            }
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    if (dark) {
                        listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f))
                    } else {
                        listOf(
                            scheme.onSurface.copy(alpha = 0.12f),
                            scheme.onSurface.copy(alpha = 0.06f)
                        )
                    }
                ),
                shape = shape
            )
    ) {
        Row(
            Modifier.fillMaxWidth().height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leadingIcon?.invoke()
            // 不使用 Miuix TextField 的自绘 squircle 背景，彻底消除输入框内右侧/圆角色块。
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (leadingIcon != null) 8.dp else 16.dp),
                textStyle = MiuixTheme.textStyles.body2.copy(
                    fontSize = 16.sp,
                    color = scheme.onSurface
                ),
                singleLine = true,
                cursorBrush = SolidColor(scheme.primary),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) { innerTextField() }
                }
            )
            trailingIcon?.invoke()
        }
    }
}
