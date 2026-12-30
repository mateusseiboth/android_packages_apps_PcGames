package org.lineageos.pcgames.hud

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.input.KeyGestureEvent

/** Starts the performance overlay again once the person's storage is unlocked, when they left it on. */
class HudBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HudState.restore(context)
}

/**
 * Turns the performance overlay on or off for the system's shortcut (Shift+F12, a key gesture of KeyGestureController
 * that sends ACTION_TOGGLE to this receiver), behind the signature permission CONTROL_HUD: no other app can show or
 * hide it.
 */
class HudCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) HudState.toggle(context)
    }

    companion object {
        const val ACTION_TOGGLE = "org.lineageos.pcgames.action.TOGGLE_HUD"
    }
}

/**
 * The overlay's shortcut, as the page shows it, once the system has it: the key gesture
 * KeyGestureEvent.KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY. Looked up by name, so this app runs on a system
 * without it and the page then leaves the shortcut out.
 */
object HudHotkey {
    const val KEYS = "Shift+F12"
    private const val GESTURE = "KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY"

    val isAvailable: Boolean by lazy { runCatching { KeyGestureEvent::class.java.getField(GESTURE) }.isSuccess }
}
