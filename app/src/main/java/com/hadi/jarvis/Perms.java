package com.hadi.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Permission centre: real grant states + a Grant button per missing one.
 * Runtime permissions are requested in place; special access (usage,
 * accessibility, notification listener, overlay, exact alarm, battery,
 * all-files) deep-links to the exact system settings screen.
 * Nothing is auto-granted — Hadi taps Allow himself, always.
 *
 * The list rebuilds itself after Grant taps and from its Refresh button;
 * {@code refresh} (may be null) is additionally invoked on Refresh so the
 * host can react. Re-calling Perms.list from onResume also works.
 */
public final class Perms {

    public static final int REQUEST_CODE = 4101;

    private Perms() {}

    private static final class Row {
        String title;
        String why;
        boolean granted;
        String[] runtime;     // non-null => runtime permission request
        Intent settings;      // non-null => special-access settings screen
        Row(String title, String why, boolean granted) {
            this.title = title; this.why = why; this.granted = granted;
        }
    }

    public static void list(final Activity a, LinearLayout container,
                            final Runnable refresh) {
        if (a == null || container == null) return;
        container.removeAllViews();
        container.setOrientation(LinearLayout.VERTICAL);

        List<Row> rows = buildRows(a);
        int grantedCount = 0;
        for (Row r : rows) if (r.granted) grantedCount++;

        LinearLayout headCard = Ui.card(a);
        LinearLayout headTop = Ui.row(a);
        TextView head = Ui.text(a,"Permissions — " + grantedCount + "/" + rows.size() + " দেওয়া আছে",
                16f, true);
        head.setLayoutParams(Ui.weight(1f));
        headTop.addView(head);
        headTop.addView(Ui.chip(a, grantedCount + "/" + rows.size(),
                grantedCount == rows.size()));
        headCard.addView(headTop);
        headCard.addView(Ui.mutedText(a,"প্রতিটা permission তুমি নিজে Allow চাপলেই চালু হবে — কিছুই auto-grant হয় না। "+ "কোনটা কেন লাগে, প্রতিটা কার্ডে লেখা আছে। Runtime permission-এ Grant, special access-এ Open বাটন সেটিংসে নিয়ে যাবে।", 13f));

        Button refreshBtn = Ui.ghostButton(a, "↻ Refresh — অবস্থা আবার দেখো",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        list(a, container, refresh);
                        if (refresh != null) refresh.run();
                    }
                });
        headCard.addView(refreshBtn);
        container.addView(headCard);

        // One-tap request for every missing runtime permission at once.
        final List<String> missingRuntime = new ArrayList<>();
        for (Row r : rows) {
            if (!r.granted && r.runtime != null) {
                for (String p : r.runtime) {
                    if (!has(a, p) && !missingRuntime.contains(p)) {
                        missingRuntime.add(p);
                    }
                }
            }
        }
        if (!missingRuntime.isEmpty()) {
            Button all = Ui.button(a,"সব runtime permission একসাথে চাও (" + missingRuntime.size() + ")",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            a.requestPermissions(missingRuntime.toArray(
                                    new String[0]), REQUEST_CODE);
                            postRefresh(a, container, refresh);
                        }
                    });
            headCard.addView(all);
        }

        for (final Row r : rows) {
            LinearLayout card = Ui.card(a);
            LinearLayout top = Ui.row(a);
            TextView title = Ui.text(a, r.title, 15.5f, true);
            title.setLayoutParams(Ui.weight(1f));
            top.addView(title);
            top.addView(Ui.chip(a, r.granted ? "✓ দেওয়া আছে" : "✗ দেওয়া হয়নি",
                    r.granted));
            card.addView(top);
            card.addView(Ui.mutedText(a, r.why, 13f));

            if (!r.granted) {
                // Runtime => in-place Grant dialog; special access => Open
                // the exact system settings screen. Both real Ui.button.
                String label = r.runtime != null
                        ? "Grant — " + r.title
                        : "Open — " + r.title + " সেটিংসে গিয়ে চালু করো";
                Button grant = Ui.button(a, label,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                grant(a, r);
                                postRefresh(a, container, refresh);
                            }
                        });
                grant.setGravity(Gravity.CENTER);
                card.addView(grant);
            } else {
                // Already granted: real ghost Open button to view/change it
                // in system settings (special screen, else app details).
                Button open = Ui.ghostButton(a, "Open — সেটিংসে দেখো / বদলাও",
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                openSettings(a, r);
                                postRefresh(a, container, refresh);
                            }
                        });
                open.setGravity(Gravity.CENTER);
                card.addView(open);
            }
            container.addView(card);
        }
    }

    private static void postRefresh(final Activity a,
                                    final LinearLayout container,
                                    final Runnable refresh) {
        // Runtime dialogs / settings return asynchronously; rebuild a few
        // times so the chips catch up without a manual tap. Guarded so a
        // screen the user already left does not rebuild pointlessly.
        Runnable rebuild = new Runnable() {
            @Override public void run() {
                if (!a.isFinishing() && container.getParent() != null) {
                    list(a, container, refresh);
                }
            }
        };
        container.postDelayed(rebuild, 1500L);
        container.postDelayed(rebuild, 4000L);
        container.postDelayed(rebuild, 9000L);
    }

    private static void grant(Activity a, Row r) {
        try {
            if (r.runtime != null && r.runtime.length > 0) {
                a.requestPermissions(r.runtime, REQUEST_CODE);
            } else if (r.settings != null) {
                a.startActivity(r.settings);
            }
        } catch (Exception e) {
            // Deep link failed on this OEM: fall back to app details.
            try {
                a.startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e2) {
                Toast.makeText(a, "Settings খোলা যায়নি — manually দাও।",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Open the settings screen for an already-granted row. */
    private static void openSettings(Activity a, Row r) {
        try {
            if (r.settings != null) {
                a.startActivity(r.settings);
                return;
            }
            a.startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            try {
                a.startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e2) {
                Toast.makeText(a, "Settings খোলা যায়নি — manually দেখো।",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---- Rows -------------------------------------------------------------------

    private static List<Row> buildRows(Activity a) {
        List<Row> rows = new ArrayList<>();
        String pkg = a.getPackageName();

        rows.add(runtime(a, "Microphone", "Voice command ও \"Jarvis\" wake word-এর জন্য",
                Manifest.permission.RECORD_AUDIO));
        rows.add(runtime(a, "Camera", "Torch জ্বালাতে",
                Manifest.permission.CAMERA));
        rows.add(runtime(a, "Contacts", "\"call অমুক\" বললে নম্বর খুঁজতে",
                Manifest.permission.READ_CONTACTS));
        rows.add(runtime(a, "Phone calls", "সরাসরি call করতে (না দিলে dialer খুলবে)",
                Manifest.permission.CALL_PHONE));
        rows.add(runtime(a, "Location", "ঠিক জায়গার নামাজের সময়ের জন্য",
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION));

        if (Build.VERSION.SDK_INT >= 33) {
            rows.add(runtime(a, "Photos & media", "Storage organizer-এর হিসাবের জন্য","android.permission.READ_MEDIA_IMAGES","android.permission.READ_MEDIA_VIDEO","android.permission.READ_MEDIA_AUDIO"));
            rows.add(runtime(a, "Notifications", "Reminder ও azan alert দেখাতে","android.permission.POST_NOTIFICATIONS"));
        } else {
            rows.add(runtime(a, "Storage", "Downloads / file organizer-এর জন্য",
                    Manifest.permission.READ_EXTERNAL_STORAGE));
        }

        // Special access ------------------------------------------------------
        Row usage = new Row("Usage access","কোন app কত data/time খরচ করছে জানতে", hasUsageAccess(a));
        usage.settings = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        rows.add(usage);

        Row a11y = new Row("Accessibility (Focus lock)","Focus চলাকালে blocked app আটকাতে", isAccessibilityOn(a));
        a11y.settings = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        rows.add(a11y);

        Row notif = new Row("Notification access","Notification digest বানাতে", isNotificationListenerOn(a));
        if (Build.VERSION.SDK_INT >= 22) {
            notif.settings = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
        } else {
            notif.settings = new Intent(Settings.ACTION_SETTINGS);
        }
        rows.add(notif);

        Row overlay = new Row("Draw over other apps","অন্য app-এর উপর Jarvis bubble / alert দেখাতে",
                Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(a));
        if (Build.VERSION.SDK_INT >= 23) {
            overlay.settings = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + pkg));
        }
        rows.add(overlay);

        if (Build.VERSION.SDK_INT >= 31) {
            boolean exact = false;
            try {
                AlarmManager am = (AlarmManager)
                        a.getSystemService(Context.ALARM_SERVICE);
                exact = am != null && am.canScheduleExactAlarms();
            } catch (Exception ignored) {}
            Row alarm = new Row("Exact alarms","Reminder / azan ঠিক মিনিটে বাজাতে", exact);
            alarm.settings = new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
                    Uri.parse("package:" + pkg));
            rows.add(alarm);
        }

        boolean batteryOk = true;
        try {
            PowerManager pm = (PowerManager)
                    a.getSystemService(Context.POWER_SERVICE);
            if (pm != null && Build.VERSION.SDK_INT >= 23) {
                batteryOk = pm.isIgnoringBatteryOptimizations(pkg);
            }
        } catch (Exception ignored) {}
        Row battery = new Row("Battery optimization off","Wake word ও reminder যেন ঘুমিয়ে না পড়ে", batteryOk);
        if (Build.VERSION.SDK_INT >= 23) {
            battery.settings = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + pkg));
        }
        rows.add(battery);

        if (Build.VERSION.SDK_INT >= 30) {
            boolean allFiles = false;
            try {
                allFiles = Environment.isExternalStorageManager();
            } catch (Exception ignored) {}
            Row files = new Row("All files access (optional)","Downloads-এর পুরো হিসাবের জন্য — না দিলেও চলবে", allFiles);
            files.settings = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                    Uri.parse("package:" + pkg));
            rows.add(files);
        }

        return rows;
    }

    private static Row runtime(Activity a, String title, String why,
                               String... permissions) {
        boolean ok = true;
        for (String p : permissions) {
            // Location row passes fine+coarse: either one is enough.
            if (Manifest.permission.ACCESS_COARSE_LOCATION.equals(p)) continue;
            if (!has(a, p)) { ok = false; break; }
        }
        if (title.equals("Location")) {
            ok = has(a, Manifest.permission.ACCESS_FINE_LOCATION)
                    || has(a, Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        Row r = new Row(title, why, ok);
        r.runtime = permissions;
        return r;
    }

    private static boolean has(Context c, String permission) {
        try {
            return c.checkSelfPermission(permission)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- Special-access state checks (also useful to the UI) ---------------------

    public static boolean hasUsageAccess(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager)
                    c.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= 29) {
                mode = ops.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), c.getPackageName());
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), c.getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isAccessibilityOn(Context c) {
        try {
            String enabled = Settings.Secure.getString(
                    c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            ComponentName me = new ComponentName(c,
                    JarvisAccessibilityService.class);
            String flat = me.flattenToString();
            String shortFlat = me.flattenToShortString();
            for (String part : enabled.split(":")) {
                if (part.equalsIgnoreCase(flat)
                        || part.equalsIgnoreCase(shortFlat)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isNotificationListenerOn(Context c) {
        try {
            String enabled = Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            ComponentName me = new ComponentName(c,
                    JarvisNotificationListenerService.class);
            String flat = me.flattenToString();
            String shortFlat = me.flattenToShortString();
            for (String part : enabled.split(":")) {
                if (part.equalsIgnoreCase(flat)
                        || part.equalsIgnoreCase(shortFlat)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
