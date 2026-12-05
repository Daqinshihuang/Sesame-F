package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.spring

/** 液态玻璃动效的弹簧参数；value/velocity 的追踪单位是「项」，不是像素。 */
object GlassSpringSpec {
    /**
     * 位置弹簧：临界阻尼（1.0），滑动到位**不冲过目标**——欠阻尼会越过目标再回来，
     * 视觉上就是「跑偏」。刚度适中保证滑行顺滑不发硬。
     */
    val value = spring<Float>(dampingRatio = 1.0f, stiffness = 360f)
    val velocity = spring<Float>(dampingRatio = 0.90f, stiffness = 500f)
    /**
     * 鼓起进度弹簧：必须单调（临界阻尼），因为它驱动着色透明度 / 折射带宽度，
     * 一旦过冲到负值就会闪黑边、抖动。
     */
    val press = spring<Float>(dampingRatio = 1.0f, stiffness = 500f)
    /** 缩放弹簧：两轴共用一条曲线，保留很轻的液态回弹而不过冲跳动。 */
    val scaleX = spring<Float>(dampingRatio = 0.85f, stiffness = 380f)
    val scaleY = spring<Float>(dampingRatio = 0.85f, stiffness = 380f)

    /** 统一胶囊的按压倍率；整栏不再跟随缩放，胶囊的膨胀是唯一按压反馈，因此略放大。 */
    const val PRESSED_SCALE = 1.15f
    /** 拖拽拉伸上限 */
    const val STRETCH_LIMIT = 0.16f
    const val FOCUS_SCALE = 1.1f
    const val REST_ALPHA = 0.10f

    /** 液滴与选中胶囊统一几何：相对 cell 的内边距（dp）。 */
    const val CAPSULE_H_INSET_DP = 6f
    const val CAPSULE_V_INSET_DP = 7f
}
