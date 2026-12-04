package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.spring

/** 液态玻璃动效的弹簧参数；value/velocity 的追踪单位是「项」，不是像素。 */
object GlassSpringSpec {
    val value = spring<Float>(dampingRatio = 1.0f, stiffness = 1000f)
    val velocity = spring<Float>(dampingRatio = 0.5f, stiffness = 300f)
    val press = spring<Float>(dampingRatio = 1.0f, stiffness = 1000f)
    val scaleX = spring<Float>(dampingRatio = 0.6f, stiffness = 250f)
    val scaleY = spring<Float>(dampingRatio = 0.7f, stiffness = 250f)

    const val PRESSED_SCALE = 78f / 56f
    const val STRETCH_LIMIT = 0.2f
    const val FOCUS_SCALE = 1.1f
    const val REST_ALPHA = 0.10f

    /** 按压时液滴内 tab 副本放大倍率增量：lerp(1f, 1f + TAB_ZOOM, progress)。 */
    const val TAB_ZOOM = 0.2f
    /** 松手后缩放回落前，位置需进入目标的此比例区间（参考 KernelSU）。 */
    const val SETTLE_FRACTION = 0.025f
    /** 液滴胶囊相对 tab 槽的宽高占比，留出悬浮感。 */
    const val DROPLET_WIDTH_RATIO = 0.86f
    const val DROPLET_HEIGHT_RATIO = 0.82f
}
