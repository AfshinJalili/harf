package com.afshinjalili.harf.accessibility

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Native raw-coordinate drag callbacks for a draggable [OverlayWindow]. */
interface OverlayDragHandler {
    fun canStartDrag(): Boolean
    fun clampPosition(x: Int, y: Int): Pair<Int, Int>
    fun onDragCommitted(x: Int, y: Int)
}

/**
 * A window of Compose [content] drawn over other apps via `TYPE_ACCESSIBILITY_OVERLAY`. Never
 * takes focus so the Target field keeps focus and the keyboard stays up.
 */
class OverlayWindow(
    context: Context,
    private val dragHandler: OverlayDragHandler? = null,
    content: @Composable () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val owner = WindowOwner()
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    )
    private val composeView = ComposeView(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setContent(content)
    }
    private val rootView = DragOverlayHost(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        addView(composeView)
    }

    private var shown = false
    val isDragging: Boolean get() = rootView.dragging

    @SuppressLint("RtlHardcoded")
    fun show(x: Int, y: Int, gravity: Int = Gravity.TOP or Gravity.LEFT, width: Int = params.width) {
        if (shown && params.x == x && params.y == y && params.gravity == gravity && params.width == width) return
        params.gravity = gravity
        params.x = x
        params.y = y
        params.width = width
        if (shown) {
            windowManager.updateViewLayout(rootView, params)
        } else {
            windowManager.addView(rootView, params)
            owner.resume()
            shown = true
        }
    }

    fun hide() {
        if (!shown) return
        rootView.resetDrag()
        owner.pause()
        windowManager.removeView(rootView)
        shown = false
    }

    fun destroy() {
        hide()
        owner.destroy()
    }

    private fun moveDuringDrag(x: Int, y: Int) {
        if (!shown || (params.x == x && params.y == y)) return
        params.x = x
        params.y = y
        windowManager.updateViewLayout(rootView, params)
    }

    private inner class DragOverlayHost(context: Context) : FrameLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var startWindowX = 0
        private var startWindowY = 0
        var dragging: Boolean = false
            private set

        fun resetDrag() {
            dragging = false
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            val handler = dragHandler ?: return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startWindowX = params.x
                    startWindowY = params.y
                    dragging = false
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!handler.canStartDrag()) return false
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                        val (clampedX, clampedY) = handler.clampPosition(
                            startWindowX + dx.roundToInt(),
                            startWindowY + dy.roundToInt(),
                        )
                        moveDuringDrag(clampedX, clampedY)
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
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
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val (clampedX, clampedY) = handler.clampPosition(
                        startWindowX + dx.roundToInt(),
                        startWindowY + dy.roundToInt(),
                    )
                    moveDuringDrag(clampedX, clampedY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    handler.onDragCommitted(params.x, params.y)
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
