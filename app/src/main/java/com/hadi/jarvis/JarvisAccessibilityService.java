package com.hadi.jarvis;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

/**
 * Focus lock enforcer. While Store "focusUntil" is in the future and no
 * emergency pass ("passUntil") is active, opening any app listed in the
 * "blocked" csv (package names or keywords like "facebook,youtube")
 * sends Hadi straight Home with a short Bangla nudge.
 *
 * Manifest:
 *   <service android:name=".JarvisAccessibilityService"
 *       android:exported="true"
 *       android:label="Jarvis Focus Lock"
 *       android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
 *     <intent-filter>
 *       <action android:name="android.accessibilityservice.AccessibilityService"/>
 *     </intent-filter>
 *     <meta-data android:name="android.accessibilityservice"
 *         android:resource="@xml/accessibility_service_config"/>
 *   </service>
 * Config xml needs: accessibilityEventTypes="typeWindowStateChanged",
 * feedbackGeneric, notificationTimeout small. We also set it in code below
 * so the service still behaves if the xml is minimal.
 */
public final class JarvisAccessibilityService extends AccessibilityService {

    private long lastToastAt = 0L;
    private String lastBlockedPkg = "";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) info = new AccessibilityServiceInfo();
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.notificationTimeout = 100;
            info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            setServiceInfo(info);
        } catch (Exception ignored) {}
        Store.putB(this, "accessibilityOn", true);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (pkg.isEmpty()) return;

        // Never block ourselves, the launcher, or system UI / settings
        // (Hadi must always be able to get out and change things).
        if (pkg.equals(getPackageName())) return;
        if (pkg.equals("com.android.systemui")
                || pkg.equals("com.android.settings")
                || pkg.contains("launcher")
                || pkg.equals("com.google.android.permissioncontroller")
                || pkg.equals("com.android.permissioncontroller")
                || pkg.equals("com.android.packageinstaller")) {
            return;
        }

        long now = System.currentTimeMillis();
        long focusUntil = Store.l(this, FocusStore.KEY_UNTIL, 0L);
        if (focusUntil <= now) return;
        long passUntil = Store.l(this, FocusStore.KEY_PASS, 0L);
        if (passUntil > now) return;

        String blocked = Store.s(this, FocusStore.KEY_BLOCKED, "");
        if (blocked.trim().isEmpty()) return;
        if (!isBlocked(pkg, blocked)) return;

        Store.put(this, "lastBlocked", pkg);
        Store.putL(this, "lastBlockedAt", now);

        performGlobalAction(GLOBAL_ACTION_HOME);

        if (!pkg.equals(lastBlockedPkg) || now - lastToastAt > 8000L) {
            lastBlockedPkg = pkg;
            lastToastAt = now;
            long mins = Math.max(1L, Math.round((focusUntil - now) / 60000.0));
            Toast.makeText(this,
                    "Focus lock চলছে, Hadi — আর " + mins
                            + " মিনিট। পড়ায় মন দাও।",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** csv entries match by exact package or as a keyword inside the package. */
    static boolean isBlocked(String pkg, String blockedCsv) {
        String p = pkg.toLowerCase(java.util.Locale.US);
        for (String raw : blockedCsv.split(",")) {
            String entry = raw.trim().toLowerCase(java.util.Locale.US);
            if (entry.isEmpty()) continue;
            if (p.equals(entry) || p.contains(entry)) return true;
        }
        return false;
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt; enforcement is event-driven.
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        Store.putB(this, "accessibilityOn", false);
        return super.onUnbind(intent);
    }
}
