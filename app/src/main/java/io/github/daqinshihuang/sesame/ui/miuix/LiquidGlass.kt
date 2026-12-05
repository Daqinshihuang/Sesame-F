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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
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
import io.github.daqinshihuang.sesame.ui.glass.liquidGlass
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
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
val GlassCardShape = RoundedCornerShape(16.dp)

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

    /** 卡片参数：标准/增强只差模糊，颜色与描边保持一致 */
    internal fun cardSpec(level: GlassLevel): GlassSpec = when (level) {
        GlassLevel.OFF -> GlassSpec(0.96f, 0.96f, 0f, 0f, 0f, null)
        GlassLevel.STANDARD -> GlassSpec(0.90f, 0.78f, 0.50f, 0.14f, 0.24f, null)
        GlassLevel.ENHANCED -> GlassSpec(0.88f, 0.70f, 0.60f, 0.10f, 0.34f, 30f)
    }

    /**
     * 底栏表面色会画在页面快照「之上」：既保留透视，又提供足够的亮度和白色反射。
     */
    internal fun navSpec(level: GlassLevel): GlassSpec = when (level) {
        GlassLevel.OFF -> GlassSpec(0.96f, 0.96f, 0f, 0f, 0f, null)
        // 表面色罩只画一遍（见 FloatingGlassNavBar），因此这里大幅降低 surfaceTop/Bottom，
        // 让身后滚动内容清晰透出；白色描边与顶部高光负责维持玻璃质感。
        GlassLevel.STANDARD -> GlassSpec(0.26f, 0.14f, 0.75f, 0.28f, 0.42f, 30f)
        GlassLevel.ENHANCED -> GlassSpec(0.18f, 0.08f, 0.95f, 0.38f, 0.58f, 30f)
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
    val shape = remember { GlassCardShape }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (glass) {
                    Brush.verticalGradient(
                        listOf(
                            scheme.surface.copy(alpha = spec.surfaceTop),
                            scheme.surface.copy(alpha = spec.surfaceBottom)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(scheme.surface.copy(alpha = 0.94f), scheme.surface.copy(alpha = 0.94f))
                    )
                }
            )
            .then(
                if (glass) {
                    Modifier.drawBehind {
                        // 顶部柔光：模拟玻璃受光面
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = spec.highlight),
                                    Color.White.copy(alpha = spec.highlight * 0.12f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.55f
                            )
                        )
                    }
                } else {
                    Modifier
                }
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    if (glass) {
                        listOf(
                            Color.White.copy(alpha = spec.borderStrong),
                            Color.White.copy(alpha = spec.borderWeak),
                            scheme.primary.copy(alpha = 0.10f)
                        )
                    } else {
                        listOf(
                            scheme.surfaceContainer.copy(alpha = 0.6f),
                            scheme.surfaceContainer.copy(alpha = 0.6f)
                        )
                    }
                ),
                shape = shape
            )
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
    val spec = LiquidGlass.navSpec(level)
    val darkGlass = scheme.surface.luminance() < 0.35f
    val blur = remember(level, darkGlass) {
        // 亮色模式下需要更重的磨砂：白底上的深色文字如果只做轻微模糊，会留下清晰的虚影，
        // 看上去像「白色半透明块」而不是玻璃；加大半径后才是奶白磨砂。
        if (level != GlassLevel.OFF) {
            spec.blurRadius?.let { LiquidGlass.blurEffect(if (darkGlass) it else it * 1.6f) }
        } else {
            null
        }
    }
    val shape = remember { RoundedCornerShape(percent = 50) }

    // 真·边缘折射：仅增强档且 API 33+；低版本回退到下方的磨砂模糊 blur
    val density = LocalDensity.current
    val canRefract = level == GlassLevel.ENHANCED && GlassSupport.canRefract
    // 亮色模式下折射会把深色内容扭成重影、且白底上看不出弯折，改用更重的磨砂更通透，
    // 暗色保留折射（在白字上更细腻），两种模式各自呈现最好的玻璃质感。
    val useRefraction = canRefract && darkGlass
    val refractionHeightPx = with(density) { LiquidGlass.refraction.dp.dp.toPx() }
    // 折射量取高度的 2 倍：让边缘弯曲真正「看得出来」。
    // 关键：模糊必须很小——先重度模糊再折射，弯的是一团模糊，等于没弯（参考图是清晰内容被弯折）。
    val refractionAmountPx = -refractionHeightPx * 2.0f
    val glassBlurPx = with(density) { 2.5.dp.toPx() }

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
            // 按压/滑动的膨胀只作用在选中胶囊（见 DropletOverlay），整栏不再跟随呼吸，
            // 液滴聚焦不被稀释，贴合 c001apk 的观感。
            // 页面快照现已包含不透明底色，黑影只会落在外部，不会透过玻璃形成灰黑内芯。
            .then(
                if (glass && backdrop != null) {
                    Modifier.shadow(
                        elevation = 22.dp,
                        shape = shape,
                        clip = false,
                        // 亮色白底上阴影更弱，需要略加深才能在页面上「浮」起来
                        ambientColor = if (darkGlass) Color(0x14000000) else Color(0x1F000000),
                        spotColor = if (darkGlass) Color(0x24000000) else Color(0x33000000)
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(
                if (glass) {
                    Brush.verticalGradient(
                        listOf(
                            scheme.surface.copy(alpha = spec.surfaceTop),
                            scheme.surface.copy(alpha = spec.surfaceBottom)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(scheme.surface.copy(alpha = 0.96f), scheme.surface.copy(alpha = 0.96f))
                    )
                }
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    if (glass) {
                        if (darkGlass) {
                            listOf(
                                Color.White.copy(alpha = spec.borderStrong),
                                Color.White.copy(alpha = spec.borderWeak)
                            )
                        } else {
                            // 亮色下白色描边在白底上会完全消失，改用中性细描边勾出玻璃轮廓
                            listOf(
                                scheme.onSurface.copy(alpha = 0.10f),
                                scheme.onSurface.copy(alpha = 0.04f)
                            )
                        }
                    } else {
                        listOf(
                            scheme.surfaceContainer.copy(alpha = 0.9f),
                            scheme.surfaceContainer.copy(alpha = 0.9f)
                        )
                    }
                ),
                shape = shape
            )
    ) {
        // 1) 身后内容快照：API 33+ 走真边缘折射（饱和度→模糊→折射），31/32 降级为磨砂模糊
        if (backdrop != null && (useRefraction || blur != null)) {
            Box(
                Modifier
                    .matchParentSize()
                    .then(
                        when {
                            useRefraction -> Modifier.liquidGlass(
                                enabled = true,
                                cornerRadiusPx = 0f, // 0 = 全圆角胶囊，随尺寸自适应
                                refractionHeightPx = refractionHeightPx,
                                refractionAmountPx = refractionAmountPx,
                                blurRadiusPx = glassBlurPx,
                            )
                            blur != null -> Modifier.graphicsLayer { renderEffect = blur }
                            else -> Modifier
                        }
                    )
                    .drawBehind {
                        translate(-offsetInParent.x, -offsetInParent.y) {
                            drawLayer(backdrop)
                        }
                    }
            )
        }
        // 2) 表面提亮必须位于快照之上；画在快照下面会被不透明页面完全盖住。
        if (glass) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        // 表面色罩只在 .background() 画一遍；这里仅补白色 veil 与顶部高光，
                        // 避免重复叠加把身后内容压暗、拉低通透度。
                        val veilAlpha = when {
                            darkGlass && level == GlassLevel.ENHANCED -> 0.025f
                            darkGlass -> 0.015f
                            level == GlassLevel.ENHANCED -> 0.07f
                            else -> 0.04f
                        }
                        drawRect(Color.White.copy(alpha = veilAlpha))
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = spec.highlight * if (darkGlass) 0.4f else 1f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.68f
                            )
                        )
                    }
            )
        }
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
    // 亮色模式下胶囊也要与整条底栏保持同样的磨砂：否则胶囊会把清晰的内容快照再画一遍，
    // 在磨砂底栏里出现一块「比其他地方更清楚」的异物。
    val lensBlur = remember(darkGlass) {
        if (!darkGlass) LiquidGlass.blurEffect(48f) else null
    }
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
                    if (!darkGlass) {
                        // 亮色：与底栏一致的磨砂，避免胶囊内出现清晰虚影
                        renderEffect = lensBlur
                    } else if (state.progress > 0f && eff != null) {
                        eff.update(
                            state.progress,
                            abs(state.stretch) / GlassSpringSpec.STRETCH_LIMIT
                        )
                        renderEffect = eff.renderEffect
                    } else {
                        renderEffect = null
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
                    drawRect(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.20f * capsuleAlpha * highlightFactor),
                                accent.copy(alpha = 0.10f * capsuleAlpha)
                            )
                        )
                    )
                    if (glass && p > 0f) {
                        drawRect(surfaceTint.copy(alpha = 0.06f * p))
                        drawRect(Color.White.copy(alpha = 0.08f * p * highlightFactor))
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.24f * p * highlightFactor),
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
                                Color.White.copy(alpha = (0.55f + 0.10f * p) * capsuleAlpha * borderFactor),
                                Color.White.copy(alpha = (0.06f + 0.06f * p) * capsuleAlpha * borderFactor)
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
        if (glass) {
            Brush.verticalGradient(
                listOf(
                    scheme.surface.copy(alpha = spec.surfaceTop),
                    scheme.surface.copy(alpha = spec.surfaceBottom)
                )
            )
        } else {
            Brush.verticalGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer))
        }
    }
}
