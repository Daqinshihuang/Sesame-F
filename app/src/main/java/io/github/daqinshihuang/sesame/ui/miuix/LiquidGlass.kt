package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
object LiquidGlass {

    private const val PREFS_NAME = "sesame_f_ui_state"
    private const val KEY_ENABLED = "liquid_glass_enabled"
    private const val KEY_MONET = "monet_enabled"
    private const val KEY_FLOATING_NAV = "floating_nav_enabled"

    private var loaded = false

    /** 液态玻璃开关；默认开启，读取本地偏好后覆盖 */
    var enabled by mutableStateOf(true)
        private set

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
        enabled = sp.getBoolean(KEY_ENABLED, true)
        monetEnabled = sp.getBoolean(KEY_MONET, true)
        floatingNavEnabled = sp.getBoolean(KEY_FLOATING_NAV, true)
        loaded = true
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        loaded = true
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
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

    val glass = LiquidGlass.enabled && LiquidGlass.supported
    val scheme = MiuixTheme.colorScheme
    val shape = remember { RoundedCornerShape(16.dp) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (glass) {
                    Brush.verticalGradient(
                        listOf(
                            scheme.surface.copy(alpha = 0.88f),
                            scheme.surface.copy(alpha = 0.70f)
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
                        // 顶部柔光：模拟玻璃受光面，替代原先的 3D 倾斜
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.04f),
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
                            Color.White.copy(alpha = 0.60f),
                            Color.White.copy(alpha = 0.10f),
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
    val glass = LiquidGlass.enabled && LiquidGlass.supported
    val blur = remember(glass) { if (glass) LiquidGlass.blurEffect(30f) else null }
    val shape = remember { RoundedCornerShape(percent = 50) }

    // 底栏相对父容器（被录制的那个 Box）的偏移，用于把内容快照对齐到底栏位置
    var offsetInParent by remember { mutableStateOf(IntOffset.Zero) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInParent()
                offsetInParent = IntOffset(pos.x.toInt(), pos.y.toInt())
            }
            .clip(shape)
            .background(
                if (glass) {
                    Brush.verticalGradient(
                        listOf(
                            scheme.surface.copy(alpha = 0.72f),
                            scheme.surface.copy(alpha = 0.55f)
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
                        listOf(
                            Color.White.copy(alpha = 0.75f),
                            Color.White.copy(alpha = 0.15f)
                        )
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
        // 1) 身后内容的模糊快照（真实 backdrop blur）
        if (glass && blur != null && backdrop != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { renderEffect = blur }
                    .drawBehind {
                        translate(-offsetInParent.x.toFloat(), -offsetInParent.y.toFloat()) {
                            drawLayer(backdrop)
                        }
                    }
            )
        }
        // 2) 玻璃高光：顶部一道亮边 + 选中项内发光
        if (glass) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.30f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.6f
                            )
                        )
                    }
            )
        }
        // 3) 条目（参照 c001apk LiquidNavigationBar：选中项胶囊底 + 拖拽滑动切换）
        // 拖拽中的临时高亮项：拖动手指经过时实时预览，松手才真正切换
        var dragIndex by remember { mutableStateOf<Int?>(null) }
        val activeIndex = dragIndex ?: selectedIndex
        Row(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragIndex = (offset.x / size.width * items.size)
                                .toInt().coerceIn(0, items.size - 1)
                        },
                        onHorizontalDrag = { change, _ ->
                            dragIndex = (change.position.x / size.width * items.size)
                                .toInt().coerceIn(0, items.size - 1)
                        },
                        onDragEnd = {
                            dragIndex?.let(onSelect)
                            dragIndex = null
                        },
                        onDragCancel = { dragIndex = null }
                    )
                }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == activeIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        // 上下留白，让选中项呈现独立的液态胶囊（c001apk 的 primaryContainer 选中底）
                        .padding(vertical = 7.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(
                            if (selected) scheme.primary.copy(alpha = if (glass) 0.16f else 0.12f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(index) },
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
    val glass = LiquidGlass.enabled && LiquidGlass.supported
    val scheme = MiuixTheme.colorScheme
    return remember(glass, scheme) {
        if (glass) {
            Brush.verticalGradient(
                listOf(
                    scheme.surface.copy(alpha = 0.88f),
                    scheme.surface.copy(alpha = 0.72f)
                )
            )
        } else {
            Brush.verticalGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer))
        }
    }
}
