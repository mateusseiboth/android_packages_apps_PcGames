package org.lineageos.pcgames.hud

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.view.Gravity
import android.view.WindowManager
import org.lineageos.pcgames.core.HudBounds
import org.lineageos.pcgames.core.HudEdge
import org.lineageos.pcgames.core.HudFrame
import org.lineageos.pcgames.core.HudPlacement
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudSize

/**
 * The overlay's window: one HudView, on the display of the game, in a corner of its window or centered on its top
 * edge. A trusted system overlay (TYPE_SECURE_SYSTEM_OVERLAY, allowed to the platform signed app) that takes no touch
 * and no focus: input goes to the game under it, and games that hide other apps' overlays do not hide it. The window
 * wraps the view, so it grows and shrinks with what the format shows. Main thread only.
 */
class HudOverlay(private val context: Context) {
    private class Shown(val displayId: Int, val windowManager: WindowManager, val view: HudView, val params: WindowManager.LayoutParams)

    private val horizontalGravity = mapOf(
        HudEdge.START to Gravity.LEFT,
        HudEdge.CENTER to Gravity.CENTER_HORIZONTAL,
        HudEdge.END to Gravity.RIGHT,
    )

    private var shown: Shown? = null

    val isShown get() = shown != null

    /** Shows the overlay on [displayId] at [position] of [window], or moves it there. */
    fun show(displayId: Int, window: HudBounds, position: HudPosition) {
        val current = shown?.takeIf { it.displayId == displayId } ?: attach(displayId) ?: return
        place(current, window, position)
    }

    fun hide() {
        val current = shown ?: return
        shown = null
        runCatching { current.windowManager.removeView(current.view) }
    }

    /** Draws a new reading. */
    fun draw(frame: HudFrame, words: HudWords, size: HudSize) {
        shown?.view?.show(frame, words, size)
    }

    private fun attach(displayId: Int): Shown? {
        hide()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return null
        val windowContext = context.createWindowContext(display, WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY, null)
        val windowManager = windowContext.getSystemService(WindowManager::class.java)
        val view = HudView(windowContext)
        val params = buildParams()
        return runCatching { windowManager.addView(view, params) }
            .map { Shown(displayId, windowManager, view, params).also { shown = it } }
            .getOrNull()
    }

    private fun place(current: Shown, window: HudBounds, position: HudPosition) {
        val display = current.windowManager.maximumWindowMetrics.bounds
        val margin = (MARGIN_DP * current.view.resources.displayMetrics.density).toInt()
        val (x, y) = HudPlacement.offsets(position, window, display.width(), display.height(), margin)
        val gravity = (if (position.isTop) Gravity.TOP else Gravity.BOTTOM) or horizontalGravity.getValue(position.edge)
        val params = current.params
        if (params.gravity == gravity && params.x == x && params.y == y) return
        params.gravity = gravity
        params.x = x
        params.y = y
        runCatching { current.windowManager.updateViewLayout(current.view, params) }
    }

    private fun buildParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "PerformanceOverlay"
        gravity = Gravity.TOP or Gravity.LEFT
        // Placed against the game's window, not pushed in by the bars: the window's own corner is the reference.
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setTrustedOverlay()
    }

    private companion object {
        const val MARGIN_DP = 12
    }
}
