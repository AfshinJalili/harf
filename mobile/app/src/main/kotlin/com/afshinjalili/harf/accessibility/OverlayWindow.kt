package com.afshinjalili.harf.accessibility

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Native raw-coordinate drag callbacks for a draggable [OverlayWindow]. */
interface OverlayDragHandler {
    fun canStartDrag(): Boolean
    fun clampPosition(x: Int, y: Int, width: Int, height: Int, gravity: Int): Pair<Int, Int>
    /** Optional snap target on drag release; when non-null, the window spring-animates to it. */
    fun snapTargetOnRelease(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        gravity: Int,
        velocityX: Float,
    ): Pair<Int, Int>? = null
    fun onDragStateChanged(dragging: Boolean) = Unit
    fun onDragMove(rawX: Float, rawY: Float) = Unit
    /**
     * Called on finger lift before snapping back to an edge. Return `true` if the drop was
     * consumed by a drag action target (skipping snap animation and position persistence).
     */
    fun onDragRelease(rawX: Float, rawY: Float): Boolean = false
    fun onDragCommitted(x: Int, y: Int)
}

/**
 * A window of Compose [content] drawn over other apps via `TYPE_ACCESSIBILITY_OVERLAY`. Never
 * takes focus so the Target field keeps focus and the keyboard stays up.
 *
 * When [animateVisibility] is enabled, enter/exit transitions run entirely inside Compose via a
 * single `CompositingStrategy.Offscreen` GPU layer with vertical padding headroom and a 1-frame
 * transparent commit (`withFrameNanos`) before `removeViewImmediate`, avoiding WindowManager /
 * ViewPropertyAnimator alpha-bleed and close-frame flashes.
 */
class OverlayWindow(
    context: Context,
    private val dragHandler: OverlayDragHandler? = null,
    private val animateVisibility: Boolean = false,
    private val excludeSystemGestures: Boolean = false,
    private val touchable: Boolean = true,
    content: @Composable () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val owner = WindowOwner()
    private val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        baseFlags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        windowAnimations = 0
    }

    private var shown = false
    private var hiding = false
    private var snapAnimator: ValueAnimator? = null
    private var targetVisible by mutableStateOf(!animateVisibility)
    private var slideBottomUp by mutableStateOf(true)
    private var transitionGeneration by mutableIntStateOf(0)
    private var snapFromZeroOnEnter = true
    val isDragging: Boolean get() = rootView.dragging || snapAnimator?.isRunning == true

    private val composeView = ComposeView(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setContent {
            if (!animateVisibility) {
                content()
            } else {
                val animProgress = remember { Animatable(0f) }
                val slideDistancePx = with(LocalDensity.current) { SLIDE_DP.dp.toPx() }
                val visible = targetVisible
                val gen = transitionGeneration

                LaunchedEffect(visible, gen) {
                    if (!ValueAnimator.areAnimatorsEnabled()) {
                        animProgress.snapTo(if (visible) 1f else 0f)
                        if (!visible && hiding) {
                            withFrameNanos { }
                            withFrameNanos { }
                            if (hiding) removeImmediately()
                        }
                        return@LaunchedEffect
                    }
                    if (visible) {
                        if (snapFromZeroOnEnter) {
                            snapFromZeroOnEnter = false
                            animProgress.snapTo(0f)
                        }
                        animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = ENTER_DURATION_MS,
                                easing = FastOutSlowInEasing,
                            ),
                        )
                    } else {
                        animProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(
                                durationMillis = EXIT_DURATION_MS,
                                easing = FastOutLinearInEasing,
                            ),
                        )
                        // Let Compose draw and SurfaceFlinger present the transparent frame before detaching.
                        withFrameNanos { }
                        withFrameNanos { }
                        if (hiding) removeImmediately()
                    }
                }

                val p = animProgress.value
                val slideDir = if (slideBottomUp) 1f else -1f
                Box(
                    modifier = Modifier
                        .padding(vertical = OVERLAY_SLIDE_PADDING_DP.dp)
                        .graphicsLayer {
                            alpha = p
                            val s = EXIT_SCALE + (1f - EXIT_SCALE) * p
                            scaleX = s
                            scaleY = s
                            translationY = slideDir * slideDistancePx * (1f - p)
                            transformOrigin = TransformOrigin(0.5f, if (slideBottomUp) 1f else 0f)
                            compositingStrategy = if (p < 0.999f) {
                                CompositingStrategy.Offscreen
                            } else {
                                CompositingStrategy.Auto
                            }
                        },
                ) {
                    content()
                }
            }
        }
    }
    private val rootView = DragOverlayHost(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        addView(composeView)
    }

    @SuppressLint("RtlHardcoded")
    fun show(x: Int, y: Int, gravity: Int = Gravity.TOP or Gravity.LEFT, width: Int = params.width) {
        val wasHiding = hiding
        if (wasHiding) {
            hiding = false
        }
        val layoutChanged = params.x != x || params.y != y || params.gravity != gravity || params.width != width
        if (shown && !wasHiding && !layoutChanged) return

        params.gravity = gravity
        params.x = x
        params.y = y
        params.width = width
        slideBottomUp = (gravity and Gravity.BOTTOM) == Gravity.BOTTOM

        if (shown) {
            runCatching { windowManager.updateViewLayout(rootView, params) }
            if (wasHiding && animateVisibility) {
                snapFromZeroOnEnter = false
                targetVisible = true
                transitionGeneration++
            }
        } else {
            if (animateVisibility) {
                snapFromZeroOnEnter = true
                targetVisible = true
                transitionGeneration++
            }
            windowManager.addView(rootView, params)
            owner.resume()
            shown = true
        }
    }

    fun hide(immediate: Boolean = false) {
        if (!shown) return
        rootView.resetDrag()
        if (immediate || !animateVisibility || !ValueAnimator.areAnimatorsEnabled()) {
            removeImmediately()
            return
        }
        if (hiding) return
        hiding = true
        targetVisible = false
        transitionGeneration++
    }

    fun destroy() {
        hide(immediate = true)
        owner.destroy()
    }

    private fun removeImmediately() {
        cancelSnapAnimation()
        hiding = false
        if (animateVisibility) {
            targetVisible = false
        }
        if (!shown) return
        owner.pause()
        runCatching { windowManager.removeViewImmediate(rootView) }
            .onFailure { runCatching { windowManager.removeView(rootView) } }
        shown = false
    }

    private fun moveDuringDrag(x: Int, y: Int) {
        if (!shown || (params.x == x && params.y == y)) return
        params.x = x
        params.y = y
        runCatching { windowManager.updateViewLayout(rootView, params) }
    }

    private fun cancelSnapAnimation() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    private fun animateSnapTo(targetX: Int, targetY: Int, onFinished: (Int, Int) -> Unit) {
        cancelSnapAnimation()
        val startX = params.x
        val startY = params.y
        if (!shown || (startX == targetX && startY == targetY) || !ValueAnimator.areAnimatorsEnabled()) {
            moveDuringDrag(targetX, targetY)
            onFinished(targetX, targetY)
            return
        }
        // Underdamped iOS-style spring curve: quick glide into the edge with a tiny crisp settle.
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_DURATION_MS
            interpolator = IOS_SPRING_INTERPOLATOR
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                val curX = (startX + (targetX - startX) * t).roundToInt()
                val curY = (startY + (targetY - startY) * t).roundToInt()
                moveDuringDrag(curX, curY)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        if (snapAnimator === animation) snapAnimator = null
                        if (!cancelled) {
                            moveDuringDrag(targetX, targetY)
                            onFinished(targetX, targetY)
                        }
                    }
                },
            )
            start()
        }
    }

    private companion object {
        const val ENTER_DURATION_MS = 140
        const val EXIT_DURATION_MS = 115
        const val SNAP_DURATION_MS = 320L
        const val EXIT_SCALE = 0.96f
        const val SLIDE_DP = 6f
        const val OVERLAY_SLIDE_PADDING_DP = 8
        // Analytic damped spring normalized so f(0)=0, f(1)=1 with subtle ~3% tactile overshoot.
        val IOS_SPRING_INTERPOLATOR = android.animation.TimeInterpolator { x ->
            if (x <= 0f) return@TimeInterpolator 0f
            if (x >= 1f) return@TimeInterpolator 1f
            val decay = exp(-6.8f * x)
            val raw = 1f - decay * cos(4.6f * x)
            val endVal = 1f - exp(-6.8f) * cos(4.6f)
            raw / endVal
        }
    }

    private inner class DragOverlayHost(context: Context) : FrameLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var startWindowX = 0
        private var startWindowY = 0
        private var velocityTracker: VelocityTracker? = null
        private val exclusionRect = Rect()
        var dragging: Boolean = false
            private set

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (excludeSystemGestures && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                exclusionRect.set(0, 0, right - left, bottom - top)
                systemGestureExclusionRects = listOf(exclusionRect)
            }
        }

        fun resetDrag() {
            cancelSnapAnimation()
            recycleVelocityTracker()
            if (dragging) {
                dragging = false
                dragHandler?.onDragStateChanged(false)
            }
        }

        private fun recycleVelocityTracker() {
            velocityTracker?.recycle()
            velocityTracker = null
        }

        private fun yDirectionSign(): Int =
            if ((params.gravity and Gravity.BOTTOM) == Gravity.BOTTOM) -1 else 1

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (hiding) return false
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            val handler = dragHandler ?: return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelSnapAnimation()
                    recycleVelocityTracker()
                    velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startWindowX = params.x
                    startWindowY = params.y
                    dragging = false
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(ev)
                    if (!handler.canStartDrag()) return false
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                        handler.onDragStateChanged(true)
                        handler.onDragMove(ev.rawX, ev.rawY)
                        val (clampedX, clampedY) = handler.clampPosition(
                            x = startWindowX + dx.roundToInt(),
                            y = startWindowY + yDirectionSign() * dy.roundToInt(),
                            width = width,
                            height = height,
                            gravity = params.gravity,
                        )
                        moveDuringDrag(clampedX, clampedY)
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    recycleVelocityTracker()
                    dragging = false
                    return false
                }
                else -> return false
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val handler = dragHandler ?: return false
            if (!dragging) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val (clampedX, clampedY) = handler.clampPosition(
                        x = startWindowX + dx.roundToInt(),
                        y = startWindowY + yDirectionSign() * dy.roundToInt(),
                        width = width,
                        height = height,
                        gravity = params.gravity,
                    )
                    moveDuringDrag(clampedX, clampedY)
                    handler.onDragMove(ev.rawX, ev.rawY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.addMovement(ev)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    recycleVelocityTracker()
                    dragging = false
                    val consumed = ev.actionMasked == MotionEvent.ACTION_UP &&
                        handler.onDragRelease(ev.rawX, ev.rawY)
                    handler.onDragStateChanged(false)
                    if (consumed) return true
                    val snapTarget = handler.snapTargetOnRelease(
                        x = params.x,
                        y = params.y,
                        width = width,
                        height = height,
                        gravity = params.gravity,
                        velocityX = vx,
                    )
                    if (snapTarget != null) {
                        handler.onDragCommitted(snapTarget.first, snapTarget.second)
                        animateSnapTo(snapTarget.first, snapTarget.second) { finalX, finalY ->
                            handler.onDragCommitted(finalX, finalY)
                        }
                    } else {
                        handler.onDragCommitted(params.x, params.y)
                    }
                    return true
                }
                else -> return true
            }
        }
    }

    private class WindowOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this).apply { performRestore(null) }

        init {
            registry.currentState = Lifecycle.State.CREATED
        }

        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        fun resume() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun pause() {
            registry.currentState = Lifecycle.State.CREATED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}
