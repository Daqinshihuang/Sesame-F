package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 单一滑动液滴的状态机（对照 WeChat-LiquidGlass 的 DropletDragController）。
 *
 * 关键设计：
 * - [position] 以「项」为单位（0..tabCount-1），由一根 value 弹簧在 tab 间连续滑行，
 *   拖拽时跟随手指、松手弹到最近项——不再是每个 tab 各一个液滴在边界跳变。
 * - 所有动画均为有限弹簧，静止后自动停帧；[progress]==0 时调用方应关闭 shader。
 * - 拖拽位置在主线程直接更新，不为每个 Move 创建位置协程；松手时位置与缩放
 *   同时回落，并继承少量手指速度，避免先跳变、再停下、最后缩小的分段感。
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

    private val posAnim = Animatable(0f)
    private val pressAnim = Animatable(0f)
    private val stretchAnim = Animatable(0f)
    private val sxAnim = Animatable(1f)
    private val syAnim = Animatable(1f)

    private var positionJob: Job? = null
    private var stretchJob: Job? = null
    private var dragging = false
    private var gestureIndex = -1
    private var dragVelocity = 0f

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
        if (abs(position - target) < 0.01f) return
        positionJob?.cancel()
        positionJob = scope.launch {
            posAnim.snapTo(position)
            posAnim.animateTo(target, GlassSpringSpec.value) { position = value }
        }
    }

    /** 手势在回调 onSelect 前调用，标记本次选中来自手势，随后的 animateToIndex 直接跳过。 */
    fun markGestureSelection(index: Int) { gestureIndex = index }

    /** 首帧/重置：直接吸附到指定项，不带动画。 */
    fun snapToIndex(scope: CoroutineScope, index: Int) {
        gestureIndex = -1
        dragVelocity = 0f
        positionJob?.cancel()
        val target = clampIndex(index.toFloat())
        position = target
        positionJob = scope.launch {
            posAnim.snapTo(target)
            pressAnim.snapTo(0f); progress = 0f
            stretchAnim.snapTo(0f); stretch = 0f
            sxAnim.snapTo(1f); scaleX = 1f
            syAnim.snapTo(1f); scaleY = 1f
        }
    }

    /** DOWN：同一颗胶囊滑到按下的项并鼓起。 */
    fun onPress(scope: CoroutineScope, index: Int) {
        positionJob?.cancel()
        val target = clampIndex(index.toFloat())
        dragging = false
        dragVelocity = 0f
        if (abs(position - target) > 0.01f) {
            positionJob = scope.launch {
                posAnim.snapTo(position)
                posAnim.animateTo(target, GlassSpringSpec.value) { position = value }
            }
        }
        pressIn(scope)
    }

    /** MOVE：位置直接跟手；只有弹性拉伸使用动画，不在每个事件里竞争位置协程。 */
    fun onDrag(scope: CoroutineScope, valueInTabs: Float, velocityInTabsPerSecond: Float) {
        dragging = true
        positionJob?.cancel()
        position = clampIndex(valueInTabs)
        dragVelocity = velocityInTabsPerSecond
        val target = (velocityInTabsPerSecond / 3f).coerceIn(-1f, 1f) *
            GlassSpringSpec.STRETCH_LIMIT
        stretchJob?.cancel()
        stretchJob = scope.launch {
            stretchAnim.animateTo(target, GlassSpringSpec.velocity) { stretch = value }
        }
    }

    /** 拖拽松手：位置和缩放同时回落；快速滑动按速度方向选择落点。 */
    fun onReleaseToIndex(scope: CoroutineScope, index: Int): Int {
        dragging = false
        positionJob?.cancel()
        releaseScale(scope)
        val target = if (abs(dragVelocity) > 0.65f) {
            clampIndex((position + dragVelocity * 0.12f).roundToInt().toFloat())
        } else {
            clampIndex(index.toFloat())
        }
        val startVelocity = dragVelocity.coerceIn(-4f, 4f) * 0.30f
        dragVelocity = 0f
        positionJob = scope.launch {
            posAnim.snapTo(position)
            posAnim.animateTo(
                target,
                GlassSpringSpec.value,
                initialVelocity = startVelocity
            ) { position = value }
        }
        return target.roundToInt()
    }

    /** 点按松手：保留仍在进行的位置滑动，同时开始缩放回落。 */
    fun onReleaseTap(scope: CoroutineScope) {
        dragging = false
        dragVelocity = 0f
        releaseScale(scope)
    }

    private fun pressIn(scope: CoroutineScope) {
        scope.launch { pressAnim.animateTo(1f, GlassSpringSpec.press) { progress = value } }
        scope.launch { sxAnim.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleX) { scaleX = value } }
        scope.launch { syAnim.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleY) { scaleY = value } }
    }

    private fun releaseScale(scope: CoroutineScope) {
        scope.launch { pressAnim.animateTo(0f, GlassSpringSpec.press) { progress = value } }
        stretchJob?.cancel()
        stretchJob = scope.launch {
            stretchAnim.animateTo(0f, GlassSpringSpec.velocity) { stretch = value }
        }
        scope.launch { sxAnim.animateTo(1f, GlassSpringSpec.scaleX) { scaleX = value } }
        scope.launch { syAnim.animateTo(1f, GlassSpringSpec.scaleY) { scaleY = value } }
    }
}
