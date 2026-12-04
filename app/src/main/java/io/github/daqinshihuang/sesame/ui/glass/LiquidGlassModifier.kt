package io.github.daqinshihuang.sesame.ui.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * 真·液态玻璃折射 Modifier。
 *
 * 把它挂在「已经把身后内容（backdrop 快照）绘制好」的节点上：本 Modifier 用一条
 * `RenderEffect` 链对这段内容做 饱和度 → 模糊 → 边缘折射，其中折射 shader 的 `content`
 * 输入由 `RenderEffect.createChainEffect` 自动绑定为上游输出，无需手动喂 bitmap。
 *
 * 层叠顺序（错了会糊）：身后内容 → 饱和度 1.5 → 模糊 → 边缘折射。罩色与高光描边由调用方
 * （如底栏/卡片容器）叠加，不在此 Modifier 内。
 *
 * 降级：非 API 33+ 或 [enabled] 为 false 时，本 Modifier 不附加任何效果，由调用方回退到
 * 磨砂模糊或纯色半透明。
 */
fun Modifier.liquidGlass(
    enabled: Boolean,
    cornerRadiusPx: Float,
    refractionHeightPx: Float,
    refractionAmountPx: Float,
    blurRadiusPx: Float,
    saturation: Float = 1.5f,
    depthEffect: Float = 0f,
): Modifier = composed {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return@composed Modifier
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // 尺寸或参数变化才重建 effect；尺寸为 0 时不建（避免除零 NaN 整块透明）
    val effect = remember(
        size, cornerRadiusPx, refractionHeightPx, refractionAmountPx,
        blurRadiusPx, saturation, depthEffect
    ) {
        if (size.width <= 0 || size.height <= 0) {
            null
        } else {
            runCatching {
                Api33.buildEffect(
                    widthPx = size.width.toFloat(),
                    heightPx = size.height.toFloat(),
                    cornerRadiusPx = cornerRadiusPx,
                    refractionHeightPx = refractionHeightPx,
                    refractionAmountPx = refractionAmountPx,
                    blurRadiusPx = blurRadiusPx,
                    saturation = saturation,
                    depthEffect = depthEffect,
                )
            }.getOrNull()
        }
    }
    Modifier
        .onSizeChanged { size = it }
        .then(if (effect != null) Modifier.graphicsLayer { renderEffect = effect } else Modifier)
}

/** 独立持有 API 33 调用，避免低版本加载类时解析 RuntimeShader / createShaderEffect。 */
private object Api33 {

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun buildEffect(
        widthPx: Float,
        heightPx: Float,
        cornerRadiusPx: Float,
        refractionHeightPx: Float,
        refractionAmountPx: Float,
        blurRadiusPx: Float,
        saturation: Float,
        depthEffect: Float,
    ): ComposeRenderEffect {
        val shader = RuntimeShader(GLASS_PANEL_SHADER)
        shader.setFloatUniform("size", widthPx, heightPx)
        shader.setFloatUniform("offset", 0f, 0f)
        // cornerRadii 顺序与 RoundedCornerShape 一致：topLeft, topRight, bottomRight, bottomLeft。
        // cornerRadiusPx <= 0 视为全圆角胶囊，取 min(w,h)/2，随实际尺寸自适应（底栏胶囊场景）。
        val r = if (cornerRadiusPx > 0f) cornerRadiusPx else minOf(widthPx, heightPx) * 0.5f
        shader.setFloatUniform("cornerRadii", r, r, r, r)
        shader.setFloatUniform("refractionHeight", refractionHeightPx)
        shader.setFloatUniform("refractionAmount", refractionAmountPx)
        shader.setFloatUniform("depthEffect", depthEffect)

        // 链：模糊（最内）→ 饱和度 → 折射（最外）。createChainEffect(outer, inner)：inner 先作用。
        val blur = RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
        val saturate = RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation) })
        )
        val refract = RenderEffect.createShaderEffect(shader)
        val saturateAfterBlur = RenderEffect.createChainEffect(saturate, blur)
        return RenderEffect.createChainEffect(refract, saturateAfterBlur).asComposeRenderEffect()
    }
}
