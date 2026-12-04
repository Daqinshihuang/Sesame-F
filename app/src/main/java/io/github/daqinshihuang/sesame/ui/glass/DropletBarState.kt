package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * 单一滑动液滴的状态机（对照 WeChat-LiquidGlass 的 DropletDragController）。
 *
 * 关键设计：
 * - [position] 以「项」为单位（0..tabCount-1），由一根 value 弹簧在 tab 间连续滑行，
 *   拖拽时跟随手指、松手弹到最近项——不再是每个 tab 各一个液滴在边界跳变。
 * - 所有动画均为有限弹簧，静止后自动停帧；[progress]==0 时调用方应关闭 shader。
 * - 松手时缩放不立即回落，而是等 [position] 进入目标区间（SETTLE_FRACTION）后再收，
 *   避免「滑到一半先缩一下」的二段感。
 *
 * 手势只有一套（由底栏 Row 统一驱动），从根源消除 tap/drag 两套手势抢事件导致的顿挫。
 */
class DropletBarState(private val tabCount: Int) {

    var position by mutableFloatStateOf(0f)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var scaleX by mutableFloatStateOf(1f)
        private set
    var scaleY by mutableFloatStateOf(1f)
        private set
    var stretch by mutableFloatStateOf(0f)
        private set

    val isDragging: Boolean get() = dragging

    private val posAnim = Animatable(0f)
    private val pressAnim = Animatable(0f)
    private val stretchAnim = Animatable(0f)
    private val sxAnim = Animatable(1f)
    private val syAnim = Animatable(1f)

    private var releaseJob: Job? = null
    private var dragging = false
    private var gestureIndex = -1

    private fun clampIndex(v: Float) = v.coerceIn(0f, (tabCount - 1).coerceAtLeast(0).toFloat())

    /**
     * 外部选中变化驱动液滴位置；拖动中忽略，避免被页面切换拽走。
     * 手势自身造成的选中变化由 [markGestureSelection] 标记后在这里跳过，
     * 否则松手后这里会再 pressIn 一次 → 「松手又鼓一下」的抖动。
     */
    fun animateToIndex(scope: CoroutineScope, index: Int) {
        if (index == gestureIndex) { gestureIndex = -1; return }
        if (dragging) return
        val target = clampIndex(index.toFloat())
        if (abs(posAnim.value - target) < 0.01f) return
        releaseJob?.cancel()
        releaseJob = scope.launch {
            // 仅滑动位置，不再叠加 pressIn/releaseScale，避免和手势动画打架
            posAnim.animateTo(target, GlassSpringSpec.value) { position = value }
        }
    }

    /** 手势在回调 onSelect 前调用，标记本次选中来自手势，随后的 animateToIndex 直接跳过。 */
    fun markGestureSelection(index: Int) { gestureIndex = index }

    /** 首帧/重置：直接吸附到指定项，不带动画。 */
    fun snapToIndex(scope: CoroutineScope, index: Int) {
        gestureIndex = -1
        scope.launch {
            val target = clampIndex(index.toFloat())
            posAnim.snapTo(target)
            position = target
            pressAnim.snapTo(0f); progress = 0f
            stretchAnim.snapTo(0f); stretch = 0f
            sxAnim.snapTo(1f); scaleX = 1f
            syAnim.snapTo(1f); scaleY = 1f
        }
    }

    /** DOWN：液滴滑到按下的项并鼓起（用弹簧滑行而非瞬移，避免「闪一下就换位」的生硬感）。 */
    fun onPress(scope: CoroutineScope, index: Int) {
        releaseJob?.cancel()
        val target = clampIndex(index.toFloat())
        if (dragging || abs(posAnim.value - target) > 0.01f) {
            dragging = false
            scope.launch {
                // snapTo 会取消上一条动画；这里用 value 弹簧滑过去，按下即有液态流动感。
                posAnim.animateTo(target, GlassSpringSpec.value) { position = value }
            }
        } else {
            dragging = false
        }
        pressIn(scope)
    }

    /** MOVE：位置直接跟手（吸附），速度喂给拉伸弹簧。 */
    fun onDrag(scope: CoroutineScope, valueInTabs: Float, normalizedVelocity: Float) {
        dragging = true
        val v = clampIndex(valueInTabs)
        scope.launch { posAnim.snapTo(v); position = v }
        val target = normalizedVelocity.coerceIn(-1f, 1f) * GlassSpringSpec.STRETCH_LIMIT
        scope.launch { stretchAnim.animateTo(target, GlassSpringSpec.velocity) { stretch = value } }
    }

    /** 拖拽松手：位置弹到最近项，到位后再回落缩放。 */
    fun onReleaseToIndex(scope: CoroutineScope, index: Int) {
        dragging = false
        releaseJob?.cancel()
        releaseJob = scope.launch {
            val target = clampIndex(index.toFloat())
            posAnim.animateTo(target, GlassSpringSpec.value) { position = value }
            waitSettled(target)
            releaseScale(scope)
        }
    }

    /** 点按松手（无拖拽）：位置不动，只回落缩放。 */
    fun onReleaseTap(scope: CoroutineScope) {
        dragging = false
        releaseJob?.cancel()
        releaseJob = scope.launch { releaseScale(scope) }
    }

    private fun pressIn(scope: CoroutineScope) {
        scope.launch { pressAnim.animateTo(1f, GlassSpringSpec.press) { progress = value } }
        scope.launch { sxAnim.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleX) { scaleX = value } }
        scope.launch { syAnim.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleY) { scaleY = value } }
    }

    private suspend fun waitSettled(target: Float) {
        val threshold = maxOf((tabCount - 1) * GlassSpringSpec.SETTLE_FRACTION, 0.001f)
        while (coroutineContext.isActive && abs(posAnim.value - target) > threshold) {
            delay(8)
        }
    }

    private suspend fun releaseScale(scope: CoroutineScope) {
        scope.launch { pressAnim.animateTo(0f, GlassSpringSpec.press) { progress = value } }
        scope.launch { stretchAnim.animateTo(0f, GlassSpringSpec.velocity) { stretch = value } }
        scope.launch { sxAnim.animateTo(1f, GlassSpringSpec.scaleX) { scaleX = value } }
        scope.launch { syAnim.animateTo(1f, GlassSpringSpec.scaleY) { scaleY = value } }
    }
}
