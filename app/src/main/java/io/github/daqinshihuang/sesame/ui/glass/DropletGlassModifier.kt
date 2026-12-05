package io.github.daqinshihuang.sesame.ui.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * 按压液滴：静止只画纯色，按下后才折射 backdrop 并开启七通道色散。
 *
 * API 32 及以下自动退化为「缩放 + 纯色高亮」；[enabled] 为 false 时只保留普通点击。
 * [backdrop] 是身后内容快照，[backdropOffset] 返回本组件左上角在快照中的像素位置。
 */
fun Modifier.dropletGlass(
    shape: androidx.compose.foundation.shape.RoundedCornerShape,
    onTap: () -> Unit,
    enabled: Boolean = true,
    refractionEnabled: Boolean = true,
    tint: Color = Color.White.copy(alpha = GlassSpringSpec.REST_ALPHA),
    backdrop: GraphicsLayer? = null,
    backdropOffset: () -> IntOffset = { IntOffset.Zero },
    dragState: DropletDragState? = null,
): Modifier = composed {
    if (!enabled) {
        return@composed Modifier
            .clip(shape)
            .background(tint)
            .clickable(onClick = onTap)
    }

    val state = dragState ?: remember { DropletDragState() }
    val scope = rememberCoroutineScope()
    val currentOnTap by rememberUpdatedState(onTap)
    val density = LocalDensity.current
    val layerShape = shape
    var size by remember { mutableStateOf(IntSize.Zero) }
    val cornerRadii = remember(size, shape, density) {
        val shapeSize = Size(size.width.toFloat(), size.height.toFloat())
        GlassCornerRadii(
            topLeft = shape.topStart.toPx(shapeSize, density),
            topRight = shape.topEnd.toPx(shapeSize, density),
            bottomRight = shape.bottomEnd.toPx(shapeSize, density),
            bottomLeft = shape.bottomStart.toPx(shapeSize, density),
        )
    }
    // KernelSU：refractionHeight = 10dp × progress，refractionAmount = 14dp × progress（比值 1.4）。
    val refractionHeightPx = with(density) { 10.dp.toPx() }
    val blurRadiusPx = with(density) { 4.dp.toPx() }
    val innerShadowBlurPx = with(density) { 6.dp.toPx() }
    val effects = remember(
        size, cornerRadii, refractionEnabled, refractionHeightPx,
        blurRadiusPx, innerShadowBlurPx
    ) {
        if (!refractionEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            !GlassSupport.canRefract || size.width <= 0 || size.height <= 0) {
            null
        } else {
            runCatching {
                DropletApi33.buildEffect(
                    widthPx = size.width.toFloat(),
                    heightPx = size.height.toFloat(),
                    cornerRadii = cornerRadii,
                    refractionHeightPx = refractionHeightPx,
                    blurRadiusPx = blurRadiusPx,
                    innerShadowBlurPx = innerShadowBlurPx,
                )
            }.getOrNull()
        }
    }

    Modifier
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    state.onDown(scope)
                    tryAwaitRelease()
                    state.onUp(scope)
                },
                onTap = { currentOnTap() }
            )
        }
        .onSizeChanged { size = it }
        .graphicsLayer {
            scaleX = state.scaleX * (1f + state.stretch)
            scaleY = state.scaleY * (1f - abs(state.stretch) * 0.5f)
            clip = true
            val currentEffects = effects
            if (state.progress > 0f && currentEffects != null) {
                currentEffects.update(state.progress, abs(state.stretch))
                renderEffect = currentEffects.renderEffect
            } else {
                // 性能红线：静止时不持有任何 shader 效果，只走下方纯色绘制。
                renderEffect = null
            }
        }
        .clip(layerShape)
        .drawBehind {
            val currentProgress = state.progress
            val currentEffects = effects
            if (currentProgress > 0f && currentEffects != null && backdrop != null) {
                val offset = backdropOffset()
                translate(-offset.x.toFloat(), -offset.y.toFloat()) {
                    drawLayer(backdrop)
                }
            }
            val currentTint = if (tint.alpha == 0f && currentProgress > 0f) {
                Color.White.copy(alpha = GlassSpringSpec.REST_ALPHA * currentProgress)
            } else {
                tint
            }
            if (currentTint.alpha > 0f) {
                drawRect(currentTint)
            }
            if (currentProgress > 0f && currentEffects != null) {
                // graphicsLayer 已按当前速度更新过 uniform，这里只补一次以拿内阴影
                currentEffects.update(currentProgress, abs(state.stretch))
                drawRect(currentEffects.innerShadowBrush)
            }
        }
}

internal data class GlassCornerRadii(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
)

/** 不在公开签名中暴露 RuntimeShader，避免低版本类加载。 */
internal class DropletEffectHolder(
    val renderEffect: ComposeRenderEffect,
    val innerShadowBrush: ShaderBrush,
    /** progress 0..1；speed 0..1（拖拽速度），用于让色散随速度增强。 */
    val update: (progress: Float, speed: Float) -> Unit,
)

internal object DropletApi33 {

    /** 参考：折射带不超过短边的 18%，避免矮胶囊上吞掉图标顶部。 */
    private const val REFRACTION_FRACTION = 0.18f

    /** 折射量取折射带的 2 倍，让清晰内容的边缘弯曲足够可见。 */
    private const val AMOUNT_RATIO = 2.0f

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun buildEffect(
        widthPx: Float,
        heightPx: Float,
        cornerRadii: GlassCornerRadii,
        refractionHeightPx: Float,
        blurRadiusPx: Float,
        innerShadowBlurPx: Float,
    ): DropletEffectHolder {
        val dropletShader = RuntimeShader(GLASS_DROPLET_SHADER)
        dropletShader.setFloatUniform("size", widthPx, heightPx)
        dropletShader.setFloatUniform("offset", 0f, 0f)
        dropletShader.setFloatUniform(
            "cornerRadii",
            cornerRadii.topLeft, cornerRadii.topRight,
            cornerRadii.bottomRight, cornerRadii.bottomLeft
        )
        dropletShader.setFloatUniform("chromaticAberration", 0.5f)
        // 参考 WeChat-LiquidGlass：矮胶囊上 depthEffect 会在折射边界拉出一圈亮环，故置 0。
        dropletShader.setFloatUniform("depthEffect", 0f)

        val innerShadowShader = RuntimeShader(GLASS_INNER_SHADOW_SHADER)
        innerShadowShader.setFloatUniform("blur", innerShadowBlurPx)
        val innerShadowBrush = object : ShaderBrush() {
            override fun createShader(size: Size): Shader {
                innerShadowShader.setFloatUniform("size", size.width, size.height)
                innerShadowShader.setFloatUniform(
                    "radius",
                    cornerRadii.topLeft.coerceAtMost(minOf(size.width, size.height) * 0.5f)
                )
                return innerShadowShader
            }
        }

        val blur = RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
        val saturate = RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })
        )
        val refract = RenderEffect.createShaderEffect(dropletShader)
        val saturateAfterBlur = RenderEffect.createChainEffect(saturate, blur)
        val effect = RenderEffect.createChainEffect(refract, saturateAfterBlur)
            .asComposeRenderEffect()

        return DropletEffectHolder(
            renderEffect = effect,
            innerShadowBrush = innerShadowBrush,
            update = { progress, speed ->
                // 折射带按实际高度钳制，且 amount 取负（参考：KernelSU 传负值）。
                val band = minOf(refractionHeightPx, heightPx * REFRACTION_FRACTION)
                dropletShader.setFloatUniform("refractionHeight", band * progress)
                dropletShader.setFloatUniform("refractionAmount", -band * AMOUNT_RATIO * progress)
                // 色散随拖拽速度增强：静止按压时克制，快速拖动时出现彩色边缘
                dropletShader.setFloatUniform(
                    "chromaticAberration",
                    (0.35f + 1.1f * speed) * progress
                )
                innerShadowShader.setFloatUniform("alpha", 0.18f * progress)
            }
        )
    }
}
