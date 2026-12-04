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
}
