package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.isRuntimeShaderSupported
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/** 卡片与导航均使用 Kyant 图层采样。增强档在支持 RuntimeShader 时启用透镜。 */
enum class GlassLevel(val code: Int, val label: String, val summary: String) {
    OFF(0, "关闭", "卡片与底栏使用不透明纯色"),
    STANDARD(1, "标准", "真实背景磨砂（Android 13+），低版本半透明渐变"),
    ENHANCED(2, "增强", "标准效果 + 边缘折射与光照（Android 13+）");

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

/** 降级卡片的视觉参数；所有页面共用同一套来源，避免观感漂移 */
internal data class GlassSpec(
    val surfaceTop: Float,
    val surfaceBottom: Float,
    val borderStrong: Float,
    val borderWeak: Float
)

val GlassCardShape: RoundedCornerShape
    @Composable get() = RoundedCornerShape(
        io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass.cardCorner
    )

/** 卡片专用的独立背景采样源，避免消费卡片自身所在的 LayerBackdrop。 */
internal val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }

object LiquidGlass {

    private const val PREFS_NAME = "sesame_x_ui_state"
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
    private var lowMemory by mutableStateOf(false)
    val effectiveLevel: GlassLevel get() = resolve(level)
    fun resolve(level: GlassLevel) = when {
            lowMemory -> GlassLevel.OFF
            level == GlassLevel.OFF -> GlassLevel.OFF
            level == GlassLevel.ENHANCED && !supported -> GlassLevel.STANDARD
            else -> level
        }

    /** 是否有任何玻璃效果（非关闭档） */
    val glassActive: Boolean
        get() = effectiveLevel != GlassLevel.OFF

    /** Monet 动态取色；默认开启（Android 12 以下无效） */
    var monetEnabled by mutableStateOf(false)
        private set

    /** 悬浮分页底栏；默认开启 */
    var floatingNavEnabled by mutableStateOf(true)
        private set

    /** 检测设备是否支持增强透镜 */
    val supported: Boolean by lazy {
        Build.VERSION.SDK_INT >= 33 && runCatching { isRuntimeShaderSupported() }.getOrDefault(false)
    }

    /** 设备是否支持 Monet 动态取色（Android 12+） */
    val monetSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun ensureLoaded(context: Context) {
        if (loaded) return
        // 玻璃不透明度与卡片圆角由「主题 → 玻璃与卡片」统一维护，两套引擎共用同一份偏好
        io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass.ensureLoaded(context)
        lowMemory = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        level = if (sp.contains(KEY_LEVEL)) {
            GlassLevel.fromCode(sp.getInt(KEY_LEVEL, GlassLevel.ENHANCED.code))
        } else {
            // 旧版只有开/关：开 → 增强档（低版本会自动降为标准），关 → 关闭档
            val migrated = if (sp.getBoolean(KEY_ENABLED, true)) GlassLevel.ENHANCED else GlassLevel.OFF
            sp.edit().putInt(KEY_LEVEL, migrated.code).apply()
            migrated
        }
        monetEnabled = sp.getBoolean(KEY_MONET, false)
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
        if (dark) CrystalPalette.nightPanel else Color.White

    /** 降级卡片参数：surfaceTop/Bottom 故意取相等，列表行填充为纯色，避免 GPU 渐变条带。 */
    internal fun cardSpec(level: GlassLevel): GlassSpec = when (level) {
        GlassLevel.OFF -> GlassSpec(0.96f, 0.96f, 0f, 0f)
        GlassLevel.STANDARD -> GlassSpec(0.92f, 0.92f, 0.98f, 0.50f)
        GlassLevel.ENHANCED -> GlassSpec(0.80f, 0.80f, 1.00f, 0.55f)
    }

    /** 仅在支持时返回模糊效果（GlassSurface 顶栏的系统 RenderEffect 路径，API 31+）；调用方需判空 */
    internal fun blurEffect(radius: Float): ComposeRenderEffect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Api31.canBlur()) {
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

@Composable
private fun Modifier.crystalPanel(source: Backdrop, shape: RoundedCornerShape, level: GlassLevel): Modifier {
    val amount = packRefraction.dp
    return drawBackdrop(backdrop = source, shape = { shape }, effects = {
        blur(GlassMaterial.blur.toPx())
        if (level == GlassLevel.ENHANCED) lens(10.dp.toPx(), amount.dp.toPx() * .32f)
    }, shadow = null)
}

@Composable
fun GlassCardColumn(
    modifier: Modifier = Modifier,
    /** 列表行等会被 LazyColumn 按项裁剪的场景传 false：投影画在项外会被裁掉，只剩暗色残边 */
    showShadow: Boolean = true,
    // 信息密集的统计和环境卡使用较强的承托色。
    specular: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val level = packLevel
    val backdrop = LocalLiquidGlassBackdrop.current
    val dark = CrystalTheme.colorScheme.surface.luminance() < .35f
    val realGlass = level != GlassLevel.OFF && backdrop != null && LiquidGlass.supported
    val homeStyle=LocalHomeStyle.current
    val radius = if(homeStyle!=HomeStyle.BLUE) homeStyle.corner else if (specular) CrystalPalette.radius else CrystalPalette.card
    val shape = RoundedCornerShape(radius)
    val panel = CrystalTheme.colorScheme.surfaceContainer
    val tint = when {
        level == GlassLevel.OFF -> 1f
        dark -> GlassMaterial.dark
        specular -> GlassMaterial.dense
        realGlass -> GlassMaterial.light
        else -> GlassMaterial.fallback
    }
    val highlight = if (dark) Color.White.copy(alpha = .14f) else GlassMaterial.rim
    val edge = CrystalTheme.colorScheme.primary.copy(alpha=if(homeStyle==HomeStyle.SEA) .16f else .08f)
    val elevation = if (showShadow && homeStyle!=HomeStyle.SEA && homeStyle!=HomeStyle.DATE) Modifier.shadow(5.dp, shape, clip = false,
        ambientColor = CrystalPalette.accent.copy(alpha = .08f),
        spotColor = CrystalPalette.accent.copy(alpha = .09f)) else Modifier
    val material = if (realGlass) Modifier.crystalPanel(requireNotNull(backdrop), shape, level) else Modifier
    val fill = Modifier.background(panel.copy(alpha = tint))
    Column(modifier.fillMaxWidth().then(elevation).then(material).clip(shape)
        .then(fill)
        .border(.8.dp, Brush.verticalGradient(listOf(highlight, edge)), shape), content = content)
}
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
    val scheme = CrystalTheme.colorScheme
    val level = packLevel
    val glass = level != GlassLevel.OFF && backdrop != null
    val darkGlass = scheme.surface.luminance() < 0.35f
    val glassBase = if (scheme.style != null) scheme.surfaceContainer else LiquidGlass.glassSurface(darkGlass)
    val blurPx = with(LocalDensity.current) { 14.dp.toPx() }
    val blur = remember(glass, blurPx) {
        if (glass) LiquidGlass.blurEffect(blurPx) else null
    }
    var offsetInParent by remember { mutableStateOf(Offset.Zero) }
    val opacity = io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass.glassOpacity
    Box(
        modifier = modifier
            .onGloballyPositioned { offsetInParent = it.positionInParent() }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        glassBase.copy(alpha = if (glass) 0.32f * opacity else 0.97f),
                        glassBase.copy(alpha = if (glass) 0.44f * opacity else 0.97f)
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
                        drawRect(Aqua.surface(darkGlass))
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
 * 独立液玻胶囊：分类标签、排序芯片等选中态统一使用。
 *
 * 观感与底栏选中液滴一致——背景磨砂 + 边缘轻微折射 + 亮边 + 柔和投影 + 浅亮玻璃面，
 * 但不参与底栏的拖拽/缩放。设备不支持真玻璃（无采样源、Android 12 以下）时
 * 降级为半透明白胶囊 + 细描边。
 */
@Composable
fun GlassCapsule(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiquidGlass.ensureLoaded(context) }
    val level = packLevel
    val backdrop = LocalLiquidGlassBackdrop.current
    val scheme = CrystalTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.35f
    val realGlass = level != GlassLevel.OFF && backdrop != null && LiquidGlass.supported

    val shape = remember { RoundedCornerShape(percent = 50) }

    val capsuleModifier = if (realGlass) {
        Modifier.crystalPanel(requireNotNull(backdrop), shape, level)
            .background(scheme.primary.copy(alpha = .09f), shape)
            .border(1.dp, scheme.primary.copy(alpha = .16f), shape)
    } else {
        Modifier
            .shadow(
                elevation = 6.dp,
                shape = shape,
                clip = false,
                ambientColor = Color(0x14000000),
                spotColor = Color(0x20000000)
            )
            .clip(shape)
            .background(Color.White.copy(alpha = if (dark) 0.10f else 0.55f), shape)
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.18f else 0.65f), shape)
    }

    Row(
        modifier = modifier.then(capsuleModifier).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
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
    val level = packLevel
    val glass = level != GlassLevel.OFF
    val spec = LiquidGlass.cardSpec(level)
    val scheme = CrystalTheme.colorScheme
    val opacity = io.github.daqinshihuang.sesame.ui.miuix.LiquidGlass.glassOpacity
    return remember(level, scheme, opacity) {
        val dark = scheme.surface.luminance() < 0.35f
        val glassBase = if(scheme.style!=null) scheme.surfaceContainer else LiquidGlass.glassSurface(dark)
        if (glass) {
            Brush.verticalGradient(
                listOf(
                    glassBase.copy(alpha = spec.surfaceTop * opacity),
                    glassBase.copy(alpha = spec.surfaceBottom * opacity)
                )
            )
        } else {
            Brush.verticalGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer))
        }
    }
}

@Composable
fun LiquidGlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val scheme = CrystalTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.35f
    val shape = remember { RoundedCornerShape(CrystalPalette.input) }
    // 与配置页搜索框完全一致：使用不透明玻璃基底，避免叠在玻璃头上时透出内层色块。
    val fill = if (dark) (if (scheme.style != null) scheme.surfaceContainer.copy(alpha = .92f) else Aqua.night.copy(alpha = .76f)) else Aqua.canvas.copy(alpha = .86f)
    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = if (dark) Color(0x12000000) else CrystalPalette.accent.copy(alpha = .10f),
                spotColor = Aqua.ink.copy(alpha = .13f)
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
                textStyle = CrystalTheme.textStyles.body2.copy(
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
