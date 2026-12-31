package com.keylink.receiver.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.keylink.core.Buttons
import com.keylink.core.InputEvent
import kotlin.math.hypot

/**
 * A drawn pointer plus injected gestures. Android only accepts complete gestures, so a drag is
 * replayed along its path when the button is released.
 */
@Suppress("DEPRECATION")
class PointerController(private val service: AccessibilityService, private val warn: (String) -> Unit) {
    private val windows = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val size = (18 * service.resources.displayMetrics.density).toInt()
    var x = -1f
        private set
    var y = -1f
        private set
    private var view: View? = null
    private val params = WindowManager.LayoutParams(
        size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private var path: Path? = null
    private var pressedAt = 0L
    private var distance = 0f
    private var pendingV = 0
    private var pendingH = 0
    private var scrolling = false

    private fun screen() = Point().also { windows.defaultDisplay.getRealSize(it) }

    private fun show() {
        val bounds = screen()
        if (x < 0) { x = bounds.x / 2f; y = bounds.y / 2f }
        x = x.coerceIn(0f, bounds.x - 1f)
        y = y.coerceIn(0f, bounds.y - 1f)
        params.x = x.toInt() - size / 2
        params.y = y.toInt() - size / 2
        val current = view
        if (current == null) {
            view = View(service).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xCC6C8CFF.toInt())
                    setStroke(size / 8, 0xFFF5F7FF.toInt())
                }
                windows.addView(this, params)
            }
        } else windows.updateViewLayout(current, params)
    }

    fun hide() {
        view?.let { windows.removeView(it) }
        view = null
        path = null
        pendingV = 0; pendingH = 0
    }

    /** Returns false for events that are not pointer input. */
    fun handle(event: InputEvent): Boolean {
        when (event) {
            is InputEvent.MouseMove -> {
                val density = service.resources.displayMetrics.density / 2f
                if (x < 0) show()
                val oldX = x
                val oldY = y
                x += event.dx * density
                y += event.dy * density
                show()
                path?.let { it.lineTo(x, y); distance += hypot(x - oldX, y - oldY) }
            }
            is InputEvent.ButtonDown -> {
                show()
                if (event.button == Buttons.LEFT) {
                    path = Path().apply { moveTo(x, y) }
                    pressedAt = SystemClock.uptimeMillis()
                    distance = 0f
                }
            }
            is InputEvent.ButtonUp -> {
                show()
                when (event.button) {
                    Buttons.LEFT -> release()
                    Buttons.RIGHT -> stroke(Path().apply { moveTo(x, y) }, 700)
                    else -> warn("Middle click is not supported on an Android target")
                }
            }
            is InputEvent.Scroll -> {
                show()
                pendingV = (pendingV + event.v).coerceIn(-12, 12)
                pendingH = (pendingH + event.h).coerceIn(-12, 12)
                scrollNext()
            }
            InputEvent.ReleaseAll -> { path = null; return false }
            else -> return false
        }
        return true
    }

    private fun release() {
        val drawn = path ?: return
        path = null
        val held = SystemClock.uptimeMillis() - pressedAt
        val slop = 12 * service.resources.displayMetrics.density
        if (distance < slop) {
            stroke(Path().apply { moveTo(x, y) }, if (held > 500) 700 else 40)
        } else stroke(drawn, held.coerceIn(150, 3000))
    }

    private fun stroke(path: Path, duration: Long, done: () -> Unit = {}) {
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) = done()
            override fun onCancelled(description: GestureDescription?) = done()
        }
        if (!service.dispatchGesture(gesture, callback, null)) {
            warn("This device does not accept simulated touches")
            done()
        }
    }

    /** A new gesture cancels the previous one, so scrolls are queued. */
    private fun scrollNext() {
        if (scrolling || (pendingV == 0 && pendingH == 0)) return
        scrolling = true
        val bounds = screen()
        val notch = 60 * service.resources.displayMetrics.density
        val startX = x.coerceIn(bounds.x * 0.1f, bounds.x * 0.9f)
        val startY = y.coerceIn(bounds.y * 0.2f, bounds.y * 0.8f)
        // Scrolling up means dragging the content down; scrolling right means dragging it left.
        val endX = (startX - pendingH * notch).coerceIn(1f, bounds.x - 1f)
        val endY = (startY + pendingV * notch).coerceIn(1f, bounds.y - 1f)
        pendingV = 0; pendingH = 0
        stroke(Path().apply { moveTo(startX, startY); lineTo(endX, endY) }, 140) {
            scrolling = false
            scrollNext()
        }
    }

    fun click() {
        if (x < 0) show()
        stroke(Path().apply { moveTo(x, y) }, 40)
    }

    fun page(up: Boolean) = handle(InputEvent.Scroll(if (up) 6 else -6, 0))
}
