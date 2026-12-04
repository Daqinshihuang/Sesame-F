package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.spring

/** 液态玻璃动效的弹簧参数；value/velocity 的追踪单位是「项」，不是像素。 */
object GlassSpringSpec {
    /**
     * 位置弹簧：临界阻尼（1.0），滑动到位**不冲过目标**——欠阻尼会越过目标再回来，
     * 视觉上就是「跑偏」。刚度适中保证滑行顺滑不发硬。
     */
    val value = spring<Float>(dampingRatio = 1.0f, stiffness = 450f)
    val velocity = spring<Float>(dampingRatio = 0.55f, stiffness = 300f)
    /**
     * 鼓起进度弹簧：必须单调（临界阻尼），因为它驱动着色透明度 / 折射带宽度，
     * 一旦过冲到负值就会闪黑边、抖动。
     */
    val press = spring<Float>(dampingRatio = 1.0f, stiffness = 500f)
    /** 缩放弹簧：X/Y 用同一组参数，避免两轴回弹不同步造成的抖动；轻微欠阻尼保留一点液态弹性。 */
    val scaleX = spring<Float>(dampingRatio = 0.78f, stiffness = 420f)
    val scaleY = spring<Float>(dampingRatio = 0.78f, stiffness = 420f)

    /** 按压鼓起倍率：c001apk 只轻微膨胀，1.08 即可，过大就生硬。 */
    const val PRESSED_SCALE = 1.08f
    /** 拖拽拉伸上限 */
    const val STRETCH_LIMIT = 0.16f
    const val FOCUS_SCALE = 1.1f
    const val REST_ALPHA = 0.10f

    /** 松手后缩放回落前，位置需进入目标的此比例区间（参考 KernelSU）。 */
    const val SETTLE_FRACTION = 0.025f
    /** 液滴与静止选中胶囊保持一致的几何：相对 cell 的内边距（dp）。 */
    const val CAPSULE_H_INSET_DP = 6f
    const val CAPSULE_V_INSET_DP = 7f
}
