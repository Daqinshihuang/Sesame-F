package io.github.daqinshihuang.sesame.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 按压/拖拽液滴状态机；所有动画均为有限弹簧，静止后自动停帧。 */
class DropletDragState {
    var progress by mutableFloatStateOf(0f)
        private set
    var stretch by mutableFloatStateOf(0f)
        private set
    var scaleX by mutableFloatStateOf(1f)
        private set
    var scaleY by mutableFloatStateOf(1f)
        private set

    private val progressAnimator = Animatable(0f)
    private val stretchAnimator = Animatable(0f)
    private val scaleXAnimator = Animatable(1f)
    private val scaleYAnimator = Animatable(1f)
    private var releaseJob: Job? = null
    private var dragActive = false

    /** DOWN：液滴鼓起并放大；取消尚未完成的回弹，避免快速连点叠加。 */
    fun onDown(scope: CoroutineScope) {
        releaseJob?.cancel()
        scope.launch {
            progressAnimator.animateTo(1f, GlassSpringSpec.press) { progress = value }
        }
        scope.launch {
            scaleXAnimator.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleX) {
                scaleX = value
            }
        }
        scope.launch {
            scaleYAnimator.animateTo(GlassSpringSpec.PRESSED_SCALE, GlassSpringSpec.scaleY) {
                scaleY = value
            }
        }
    }

    /** 父拖拽手势接管期间，忽略子 tap 手势取消产生的提前 UP。 */
    fun onDragStart(scope: CoroutineScope) {
        dragActive = true
        onDown(scope)
    }

    fun onDragEnd(scope: CoroutineScope) {
        dragActive = false
        onUp(scope)
    }

    /** MOVE：速度先按项宽归一化，再限制到 STRETCH_LIMIT。 */
    fun onMove(scope: CoroutineScope, normalizedVelocity: Float) {
        val target = normalizedVelocity.coerceIn(-1f, 1f) * GlassSpringSpec.STRETCH_LIMIT
        scope.launch {
            stretchAnimator.animateTo(target, GlassSpringSpec.velocity) { stretch = value }
        }
    }

    /** UP：先让液滴位置/拉伸接近静止，再回落缩放，避免松手时二次缩放。 */
    fun onUp(scope: CoroutineScope) {
        if (dragActive) return
        releaseJob?.cancel()
        releaseJob = scope.launch {
            launch {
                progressAnimator.animateTo(0f, GlassSpringSpec.press) { progress = value }
            }
            val stretchJob = launch {
                stretchAnimator.animateTo(0f, GlassSpringSpec.velocity) { stretch = value }
            }
            stretchJob.join()
            if (abs(stretchAnimator.value) <= 0.01f) {
                coroutineScope {
                    launch {
                        scaleXAnimator.animateTo(1f, GlassSpringSpec.scaleX) { scaleX = value }
                    }
                    launch {
                        scaleYAnimator.animateTo(1f, GlassSpringSpec.scaleY) { scaleY = value }
                    }
                }
            }
        }
    }
}
