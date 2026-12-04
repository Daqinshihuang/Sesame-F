package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.spring

/** 液态玻璃动效的弹簧参数；value/velocity 的追踪单位是「项」，不是像素。 */
object GlassSpringSpec {
    /**
     * 位置弹簧：欠阻尼（0.82）让液滴滑行到位时有一点点「落定」的余韵，
     * 而不是硬邦邦地急停——这是消除「生硬」的关键。
     */
    val value = spring<Float>(dampingRatio = 0.82f, stiffness = 520f)
    val velocity = spring<Float>(dampingRatio = 0.55f, stiffness = 300f)
    /** 鼓起弹簧：欠阻尼 + 中刚度，按压时轻微过冲后回稳，像真的液态鼓起。 */
    val press = spring<Float>(dampingRatio = 0.70f, stiffness = 380f)
    val scaleX = spring<Float>(dampingRatio = 0.58f, stiffness = 360f)
    val scaleY = spring<Float>(dampingRatio = 0.66f, stiffness = 360f)

    /**
     * 按压鼓起倍率：iOS 26 液滴只「微微抬起」，1.10 已经能读出浮起感；
     * 之前 78/56≈1.39 会把图标放大到变形，观感生硬。
     */
    const val PRESSED_SCALE = 1.10f
    /** 拖拽拉伸上限 */
    const val STRETCH_LIMIT = 0.16f
    const val FOCUS_SCALE = 1.1f
    const val REST_ALPHA = 0.10f

    /** 按压时液滴内 tab 副本放大倍率增量：lerp(1f, 1f + TAB_ZOOM, progress)。 */
    const val TAB_ZOOM = 0.14f
    /** 松手后缩放回落前，位置需进入目标的此比例区间（参考 KernelSU）。 */
    const val SETTLE_FRACTION = 0.025f
    /** 液滴胶囊相对 tab 槽的宽高占比，留出悬浮感。 */
    const val DROPLET_WIDTH_RATIO = 0.92f
    const val DROPLET_HEIGHT_RATIO = 0.78f
}
