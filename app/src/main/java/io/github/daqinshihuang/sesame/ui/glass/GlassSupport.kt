package io.github.daqinshihuang.sesame.ui.glass

import android.os.Build

/**
 * 液态玻璃能力探测与降级判定。
 *
 * 真玻璃（边缘折射）依赖 API 33+ 的 AGSL `RuntimeShader`；磨砂模糊依赖 API 31+ 的 `RenderEffect`。
 * 低版本必须静默降级，不允许直接崩溃。
 *
 * 降级矩阵：
 * - API 33+：饱和度 1.5 → 模糊 → 边缘折射（真玻璃）
 * - API 32：饱和度 + 模糊，去折射（磨砂）
 * - API ≤31：纯色半透明表面，折射开关置灰
 */
object GlassSupport {
    /** API 33+ 才有 AGSL RuntimeShader，可做真正的边缘折射 */
    val canUseShader: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** API 31+ 才有 RenderEffect 模糊 */
    val canBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** 是否能呈现「真玻璃」（折射 + 模糊全链路） */
    val canRefract: Boolean
        get() = canUseShader
}
