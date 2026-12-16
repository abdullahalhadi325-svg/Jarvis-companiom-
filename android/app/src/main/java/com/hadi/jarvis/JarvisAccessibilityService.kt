package com.hadi.jarvis

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Focus lock enforcement: while a lock session is active and no
 * emergency pass is running, opening a blocked app sends Hadi home
 * with a reminder. Lock state lives in app-private prefs, written by
 * the JarvisNative plugin from the UI.
 */
class JarvisAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val prefs = getSharedPreferences("jarvis_focus", MODE_PRIVATE)
        val lockUntil = prefs.getLong("lockUntil", 0)
        val passUntil = prefs.getLong("passUntil", 0)
        val now = System.currentTimeMillis()
        if (now > lockUntil || now < passUntil) return
        val blocked = (prefs.getString("blocked", "") ?: "")
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (pkg in blocked) {
            prefs.edit().putString("lastBlocked", pkg)
                .putLong("lastBlockedAt", now).apply()
            Toast.makeText(
                this, "Jarvis: focus lock cholche boss", Toast.LENGTH_SHORT
            ).show()
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    override fun onInterrupt() {}
}
