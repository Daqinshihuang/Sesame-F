package io.github.daqinshihuang.sesame.ui.glass

/**
 * 液态玻璃 AGSL shader 源码常量。
 *
 * 圆角矩形 SDF（有符号距离场）与其梯度、以及「面板透镜」折射算法参照 c001apk / 微信液态玻璃
 * 公开实现，本仓库仅做 Kotlin 常量化与 Compose 接入；原始算法版权归原作者所有。
 *
 * 设计要点（不要改坏）：
 * - 「玻璃只弯边、中间透亮」：`refractionHeight` 以内的边缘带才发生折射，面板中央区域直接
 *   `return content.eval(coord)` 原样透出，绝不会整块折射成水波纹。
 * - `content` 是被采样内容的输入 shader。本仓库用 `RenderEffect.createChainEffect` 把
 *   「模糊 → 饱和度」的输出作为 `content` 自动喂给折射 shader，因此这里不需要、也不应再
 *   手动 `setInputShader`。
 * - 所有尺寸入参均为**像素**，且必须非零（0 尺寸会除零产生 NaN，整块变透明）。
 */

/** 圆角矩形 SDF 与其梯度，供面板透镜 / 液滴透镜共用，拼接在各自 main 之前。 */
internal const val GLASS_SDF_SOURCE = """
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y; else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x; else return radii.w;
    }
}
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}
float2 clampToContent(float2 coord, float2 size) {
    // 与裁剪后的 backdrop 对齐，半像素内缩可避免边缘越界、黑边和陈旧采样。
    return clamp(coord, float2(0.5), max(size - float2(0.5), float2(0.5)));
}
"""

/**
 * 面板透镜：边缘折射。仅在距边缘 `refractionHeight` 内的带状区域把采样坐标沿法线外推，
 * 形成「背景在玻璃边缘被弯曲」的观感；`refractionAmount` 取负值使采样向内、边缘外凸。
 */
internal const val GLASS_PANEL_LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) { return content.eval(clampToContent(coord, size)); }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize,
            gradRadius) + depthEffect * normalize(centeredCoord));
    float2 refractedCoord = coord + d * grad;
    return content.eval(clampToContent(refractedCoord, size));
}
"""

/** 面板透镜完整 shader = SDF + 透镜 main。 */
internal const val GLASS_PANEL_SHADER = GLASS_SDF_SOURCE + GLASS_PANEL_LENS_SHADER

/** 液滴透镜：按压时边缘鼓起，并对折射结果做七通道色散。 */
internal const val GLASS_DROPLET_LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;
float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) { return content.eval(clampToContent(coord, size)); }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize,
            gradRadius) + depthEffect * normalize(centeredCoord));
    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration
            * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;
    half4 color = half4(0.0);
    half4 red = content.eval(clampToContent(refractedCoord + dispersedCoord, size));
    color.r += red.r / 3.5; color.a += red.a / 7.0;
    half4 orange = content.eval(clampToContent(refractedCoord + dispersedCoord * (2.0 / 3.0), size));
    color.r += orange.r / 3.5; color.g += orange.g / 7.0; color.a += orange.a / 7.0;
    half4 yellow = content.eval(clampToContent(refractedCoord + dispersedCoord * (1.0 / 3.0), size));
    color.r += yellow.r / 3.5; color.g += yellow.g / 3.5; color.a += yellow.a / 7.0;
    half4 green = content.eval(clampToContent(refractedCoord, size));
    color.g += green.g / 3.5; color.a += green.a / 7.0;
    half4 cyan = content.eval(clampToContent(refractedCoord - dispersedCoord * (1.0 / 3.0), size));
    color.g += cyan.g / 3.5; color.b += cyan.b / 3.0; color.a += cyan.a / 7.0;
    half4 blue = content.eval(clampToContent(refractedCoord - dispersedCoord * (2.0 / 3.0), size));
    color.b += blue.b / 3.0; color.a += blue.a / 7.0;
    half4 purple = content.eval(clampToContent(refractedCoord - dispersedCoord, size));
    color.r += purple.r / 7.0; color.b += purple.b / 3.0; color.a += purple.a / 7.0;
    return color;
}
"""

/** 液滴透镜完整 shader = SDF + 七通道色散 main。 */
internal const val GLASS_DROPLET_SHADER = GLASS_SDF_SOURCE + GLASS_DROPLET_LENS_SHADER

/** 柔和内阴影，避免液滴边缘出现硬描边。 */
internal const val GLASS_INNER_SHADOW_SOURCE = """
uniform float2 size;
uniform float radius;
uniform float blur;
uniform float alpha;
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float sd = sdRoundedRect(coord - halfSize, halfSize, radius);
    float t = 1.0 - smoothstep(0.0, blur, -sd);
    half a = half(alpha * t * t);
    return half4(0.0, 0.0, 0.0, a);
}
"""

internal const val GLASS_INNER_SHADOW_SHADER = GLASS_SDF_SOURCE + GLASS_INNER_SHADOW_SOURCE
