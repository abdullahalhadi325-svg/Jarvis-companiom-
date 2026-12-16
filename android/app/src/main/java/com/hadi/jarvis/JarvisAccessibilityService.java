package com.hadi.jarvis;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

public class JarvisAccessibilityService extends AccessibilityService {
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null
                || event.getEventType()
                    != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (pkg.equals(getPackageName())) return;
        SharedPreferences prefs =
            getSharedPreferences("jarvis_focus", MODE_PRIVATE);
        long lockUntil = prefs.getLong("lockUntil", 0);
        long passUntil = prefs.getLong("passUntil", 0);
        long now = System.currentTimeMillis();
        if (now > lockUntil || now < passUntil) return;
        String blocked = prefs.getString("blocked", "");
        if (blocked == null) blocked = "";
        for (String b : blocked.split(",")) {
            if (pkg.equals(b.trim()) && !b.trim().isEmpty()) {
                prefs.edit().putString("lastBlocked", pkg)
                    .putLong("lastBlockedAt", now).apply();
                Toast.makeText(this,
                    "Jarvis: focus lock cholche boss",
                    Toast.LENGTH_SHORT).show();
                performGlobalAction(GLOBAL_ACTION_HOME);
                return;
            }
        }
    }

    @Override
    public void onInterrupt() { }
}
