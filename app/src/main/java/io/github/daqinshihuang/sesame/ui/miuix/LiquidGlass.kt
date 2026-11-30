package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 液态玻璃面板（自研实现）。
 *
 * Miuix 稳定版（0.9.4）不提供 glass 模块，官方 `Modifier.glassPanel` 只存在于 0.9.5 预发布版，
 * 且会连带把 Compose foundation 升到 RC。这里不引入冲突依赖，用 Compose 原生能力实现同款观感：
 *
 * - 半透明圆角卡片 + 渐变描边；
 * - 指针位置驱动的倾斜高光（轻微 3D 倾斜 + 跟随光斑）；
 * - Android 12（API 31）及以上用 [RenderEffect] 对光斑层做磨砂模糊；
 * - 系统过低或设备无法创建渲染效果时，静默降级为普通半透明卡片，不弹窗、不崩溃。
 */
object LiquidGlass {

    private const val PREFS_NAME = "sesame_f_ui_state"
    private const val KEY_ENABLED = "liquid_glass_enabled"

    private var loaded = false

    /** 开关状态；默认开启，读取本地偏好后覆盖 */
    var enabled by mutableStateOf(true)
        private set

    /** 设备是否支持玻璃效果（API 31+ 且能创建 RenderEffect） */
    val supported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Api31.canBlur()
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        enabled = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)
        loaded = true
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        loaded = true
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
    }

    /** 独立持有 API 31 调用，避免低版本加载类时解析 RenderEffect */
    private object Api31 {
        @RequiresApi(Build.VERSION_CODES.S)
        fun canBlur(): Boolean = runCatching {
            RenderEffect.createBlurEffect(1f, 1f, Shader.TileMode.CLAMP)
        }.isSuccess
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

    // 指针位置（归一化），用于倾斜与高光跟随；抬起后回正
    var tiltX by remember { mutableFloatStateOf(0.5f) }
    var tiltY by remember { mutableFloatStateOf(0.5f) }
    var pressing by remember { mutableStateOf(false) }
    val lightX by animateFloatAsState(if (pressing) tiltX else 0.5f, tween(240))
    val lightY by animateFloatAsState(if (pressing) tiltY else 0.5f, tween(240))

    val tiltModifier = if (glass) {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    // Initial 阶段只观察、不消费，子项的点击/滚动不受影响
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val active = event.changes.firstOrNull { it.pressed }
                    if (active != null) {
                        val w = size.width.coerceAtLeast(1)
                        val h = size.height.coerceAtLeast(1)
                        tiltX = (active.position.x / w).coerceIn(0f, 1f)
                        tiltY = (active.position.y / h).coerceIn(0f, 1f)
                        pressing = true
                    } else if (pressing) {
                        pressing = false
                    }
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (glass) {
                    rotationX = (0.5f - lightY) * 3.5f
                    rotationY = (lightX - 0.5f) * 3.5f
                    cameraDistance = 20f * density
                }
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (glass) {
                        listOf(
                            scheme.surface.copy(alpha = 0.90f),
                            scheme.surface.copy(alpha = 0.72f)
                        )
                    } else {
                        listOf(
                            scheme.surface.copy(alpha = 0.94f),
                            scheme.surface.copy(alpha = 0.94f)
                        )
                    }
                )
            )
            .then(tiltModifier)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    if (glass) {
                        listOf(
                            Color.White.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.10f),
                            scheme.primary.copy(alpha = 0.12f)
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
        if (glass) {
            // 磨砂光斑：iOS 26 风格的低饱和色块，经 RenderEffect 模糊后作为玻璃底纹
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            renderEffect = Api31Holder.blur(42f)
                        }
                    }
                    .drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(
                                    scheme.primary.copy(alpha = 0.26f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.14f, size.height * 0.02f),
                                radius = size.minDimension * 1.1f
                            )
                        )
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.55f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.86f, size.height * 0.18f),
                                radius = size.minDimension * 0.9f
                            )
                        )
                    }
            )
            // 倾斜跟随高光
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (pressing) 0.40f else 0.18f),
                                    Color.White.copy(alpha = 0.05f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * lightX, size.height * lightY),
                                radius = size.maxDimension * 0.85f
                            )
                        )
                    }
            )
        }
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** 供 [GlassCardColumn] 在 API 31+ 创建模糊效果；低版本不会调用 */
private object Api31Holder {
    @RequiresApi(Build.VERSION_CODES.S)
    fun blur(radius: Float): androidx.compose.ui.graphics.RenderEffect =
        RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP).asComposeRenderEffect()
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
                    scheme.surface.copy(alpha = 0.90f),
                    scheme.surface.copy(alpha = 0.74f)
                )
            )
        } else {
            Brush.verticalGradient(listOf(scheme.surfaceContainer, scheme.surfaceContainer))
        }
    }
}
