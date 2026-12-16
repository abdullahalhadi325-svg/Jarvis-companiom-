package com.hadi.jarvis;

import android.Manifest;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;

/** JarvisNative (Java) — real device state/actions. No Kotlin: the Kotlin
 *  plugin registration crashed process on Huawei P30 Android 10 (v11-v14),
 *  while v15 with registration disabled opened fine. */
@CapacitorPlugin(name = "JarvisNative")
public class JarvisNativePlugin extends Plugin {

    private boolean granted(String p) {
        return ContextCompat.checkSelfPermission(getContext(), p)
            == PackageManager.PERMISSION_GRANTED;
    }

    private boolean accessibilityEnabled() {
        String enabled = Settings.Secure.getString(
            getContext().getContentResolver(),
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        for (String s : enabled.split(":")) {
            if (s.startsWith(getContext().getPackageName() + "/")) return true;
        }
        return false;
    }

    private boolean usageAccessEnabled() {
        AppOpsManager appOps = (AppOpsManager) getContext()
            .getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getContext().getPackageName());
        } else {
            mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getContext().getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    @PluginMethod
    public void getPermissionStates(PluginCall call) {
        try {
        PowerManager pm = (PowerManager) getContext()
            .getSystemService(Context.POWER_SERVICE);
        AlarmManager alarm = (AlarmManager) getContext()
            .getSystemService(Context.ALARM_SERVICE);
        JSObject ret = new JSObject();
        ret.put("mic", granted(Manifest.permission.RECORD_AUDIO));
        ret.put("notifications", NotificationManagerCompat
            .getEnabledListenerPackages(getContext())
            .contains(getContext().getPackageName()));
        ret.put("accessibility", accessibilityEnabled());
        ret.put("usage", usageAccessEnabled());
        ret.put("overlay", Settings.canDrawOverlays(getContext()));
        ret.put("alarms", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ? alarm.canScheduleExactAlarms() : true);
        ret.put("battery", pm.isIgnoringBatteryOptimizations(
            getContext().getPackageName()));
        ret.put("media", Build.VERSION.SDK_INT >= 33
            ? granted("android.permission.READ_MEDIA_IMAGES")
            : granted(Manifest.permission.READ_EXTERNAL_STORAGE));
        ret.put("location", granted(Manifest.permission.ACCESS_FINE_LOCATION));
        ret.put("camera", granted(Manifest.permission.CAMERA));
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }


    private void requestRuntime(String[] perms, int code) {
        android.app.Activity a = getActivity();
        if (a == null) throw new IllegalStateException("activity unavailable");
        ActivityCompat.requestPermissions(a, perms, code);
    }

    private void openSettings(String action, boolean withUri) {
        Intent intent = new Intent(action);
        if (withUri) intent.setData(
            Uri.parse("package:" + getContext().getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(intent);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        try {
        String name = call.getString("name");
        if (name == null) { call.reject("name required"); return; }
        switch (name) {
            case "mic":
                requestRuntime(
                    new String[]{Manifest.permission.RECORD_AUDIO}, 7101); break;
            case "camera":
                requestRuntime(
                    new String[]{Manifest.permission.CAMERA}, 7101); break;
            case "location":
                requestRuntime(
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 7101); break;
            case "contacts":
                requestRuntime(
                    new String[]{Manifest.permission.READ_CONTACTS}, 7101); break;
            case "phone":
                requestRuntime(
                    new String[]{Manifest.permission.CALL_PHONE}, 7101); break;
            case "media":
                requestRuntime(
                    new String[]{Build.VERSION.SDK_INT >= 33
                        ? "android.permission.READ_MEDIA_IMAGES"
                        : Manifest.permission.READ_EXTERNAL_STORAGE}, 7101); break;
            case "runtimeAll":
                // One system dialog sequence for every runtime permission.
                List<String> perms = new ArrayList<>();
                perms.add(Manifest.permission.RECORD_AUDIO);
                perms.add(Manifest.permission.CAMERA);
                perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
                perms.add(Manifest.permission.READ_CONTACTS);
                perms.add(Manifest.permission.CALL_PHONE);
                perms.add(Build.VERSION.SDK_INT >= 33
                    ? "android.permission.READ_MEDIA_IMAGES"
                    : Manifest.permission.READ_EXTERNAL_STORAGE);
                requestRuntime(
                    perms.toArray(new String[0]), 7102); break;
            case "notifications":
                openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, false); break;
            case "accessibility":
                openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, false); break;
            case "usage":
                openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, true); break;
            case "overlay":
                openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true); break;
            case "alarms":
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true);
                break;
            case "battery":
                openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true); break;
            default:
                call.reject("unknown permission: " + name); return;
        }
        JSObject ret = new JSObject();
        ret.put("opened", name);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getDeviceStatus(PluginCall call) {
        try {
        Intent battery = getContext().registerReceiver(
            null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = battery != null
            ? battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
        int scale = battery != null
            ? battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
        int status = battery != null
            ? battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1) : -1;
        StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
        ConnectivityManager cm = (ConnectivityManager) getContext()
            .getSystemService(Context.CONNECTIVITY_SERVICE);
        String network = "offline";
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) network = "wifi";
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) network = "mobile";
            else network = "online";
        }
        JSObject ret = new JSObject();
        ret.put("batteryPercent", level >= 0 ? level * 100 / scale : -1);
        ret.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING
            || status == BatteryManager.BATTERY_STATUS_FULL);
        ret.put("storageFreeBytes", stat.getAvailableBytes());
        ret.put("storageTotalBytes", stat.getTotalBytes());
        ret.put("network", network);
        ret.put("androidVersion", Build.VERSION.RELEASE);
        ret.put("sdkInt", Build.VERSION.SDK_INT);
        ret.put("model", Build.MODEL);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void openApp(PluginCall call) {
        try {
        String target = call.getString("app", "").toLowerCase();
        Map<String, String> packages = new HashMap<>();
        packages.put("facebook", "com.facebook.katana");
        packages.put("messenger", "com.facebook.orca");
        packages.put("whatsapp", "com.whatsapp");
        packages.put("instagram", "com.instagram.android");
        packages.put("telegram", "org.telegram.messenger");
        packages.put("youtube", "com.google.android.youtube");
        packages.put("chrome", "com.android.chrome");
        packages.put("gmail", "com.google.android.gm");
        packages.put("maps", "com.google.android.apps.maps");
        packages.put("drive", "com.google.android.apps.docs");
        packages.put("calendar", "com.google.android.calendar");
        packages.put("clock", "com.google.android.deskclock");
        Intent intent;
        switch (target) {
            case "camera":
                intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE); break;
            case "settings":
                intent = new Intent(Settings.ACTION_SETTINGS); break;
            case "gallery":
                intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("content://media/internal/images/media")); break;
            case "contacts":
                intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("content://contacts/people/")); break;
            default: {
                String pkg = packages.containsKey(target) ? packages.get(target) : target;
                intent = getContext().getPackageManager()
                    .getLaunchIntentForPackage(pkg);
            }
        }
        if (intent == null) { call.reject("app not found: " + target); return; }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(intent);
        JSObject ret = new JSObject();
        ret.put("opened", target);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void setTorch(PluginCall call) {
        try {
        boolean on = call.getBoolean("on", true);
        try {
            CameraManager cm = (CameraManager) getContext()
                .getSystemService(Context.CAMERA_SERVICE);
            String cameraId = null;
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { cameraId = id; break; }
            }
            if (cameraId == null) { call.reject("no flashlight"); return; }
            cm.setTorchMode(cameraId, on);
            JSObject ret = new JSObject();
            ret.put("on", on);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("torch failed: " + e.getMessage());
        }
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    private File modelsDir() {
        File dir = new File(getContext().getFilesDir(), "models");
        dir.mkdirs();
        return dir;
    }

    @PluginMethod
    public void listModels(PluginCall call) {
        try {
        JSArray arr = new JSArray();
        File[] files = modelsDir().listFiles();
        if (files != null) {
            for (File f : files) {
                JSObject item = new JSObject();
                item.put("file", f.getName());
                item.put("bytes", f.length());
                arr.put(item);
            }
        }
        JSObject ret = new JSObject();
        ret.put("models", arr);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void downloadModel(final PluginCall call) {
        try {
        final String url = call.getString("url");
        final String file = call.getString("file");
        final String expectedSha = call.getString("sha256");
        if (url == null || file == null) { call.reject("url/file required"); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection();
                    conn.setConnectTimeout(30000);
                    conn.setReadTimeout(60000);
                    conn.connect();
                    long total = conn.getContentLengthLong();
                    File dest = new File(modelsDir(), file);
                    File tmp = new File(modelsDir(), file + ".part");
                    InputStream input = conn.getInputStream();
                    FileOutputStream output = new FileOutputStream(tmp);
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0;
                    int lastPct = -1;
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        output.write(buffer, 0, read);
                        done += read;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != lastPct) {
                            lastPct = pct;
                            JSObject data = new JSObject();
                            data.put("file", file);
                            data.put("percent", pct);
                            data.put("bytes", done);
                            data.put("totalBytes", total);
                            notifyListeners("modelDownloadProgress", data);
                        }
                    }
                    output.close();
                    input.close();
                    if (expectedSha != null && !expectedSha.isEmpty()) {
                        MessageDigest digest = MessageDigest.getInstance("SHA-256");
                        FileInputStream ins = new FileInputStream(tmp);
                        byte[] buf = new byte[64 * 1024];
                        int r;
                        while ((r = ins.read(buf)) >= 0) digest.update(buf, 0, r);
                        ins.close();
                        StringBuilder sb = new StringBuilder();
                        for (byte b : digest.digest())
                            sb.append(String.format("%02x", b));
                        if (!sb.toString().equalsIgnoreCase(expectedSha)) {
                            tmp.delete();
                            call.reject("sha256 mismatch for " + file);
                            return;
                        }
                    }
                    if (dest.exists()) dest.delete();
                    tmp.renameTo(dest);
                    JSObject ret = new JSObject();
                    ret.put("file", file);
                    ret.put("bytes", dest.length());
                    call.resolve(ret);
                } catch (Exception e) {
                    call.reject("download failed: " + e.getMessage());
                }
            }
        }).start();
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void deleteModel(PluginCall call) {
        try {
        String file = call.getString("file");
        if (file == null) { call.reject("file required"); return; }
        JSObject ret = new JSObject();
        ret.put("deleted", new File(modelsDir(), file).delete());
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    private PendingIntent reminderIntent(int id, String title, String body) {
        Intent intent = new Intent(getContext(), ReminderReceiver.class);
        intent.putExtra("id", id);
        intent.putExtra("title", title);
        intent.putExtra("body", body);
        return PendingIntent.getBroadcast(getContext(), id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @PluginMethod
    public void scheduleReminder(PluginCall call) {
        try {
        Integer id = call.getInt("id");
        Long atMillis = call.getLong("atMillis");
        if (id == null || atMillis == null) {
            call.reject("id/atMillis required"); return;
        }
        String title = call.getString("title", "Jarvis");
        String body = call.getString("body", "");
        AlarmManager alarm = (AlarmManager) getContext()
            .getSystemService(Context.ALARM_SERVICE);
        try {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                atMillis, reminderIntent(id, title, body));
        } catch (SecurityException e) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                atMillis, reminderIntent(id, title, body));
        }
        JSObject ret = new JSObject();
        ret.put("scheduled", id);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void cancelReminder(PluginCall call) {
        try {
        Integer id = call.getInt("id");
        if (id == null) { call.reject("id required"); return; }
        AlarmManager alarm = (AlarmManager) getContext()
            .getSystemService(Context.ALARM_SERVICE);
        alarm.cancel(reminderIntent(id, "", ""));
        JSObject ret = new JSObject();
        ret.put("cancelled", id);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    private String labelFor(String pkg) {
        try {
            ApplicationInfo info = getContext().getPackageManager()
                .getApplicationInfo(pkg, 0);
            return getContext().getPackageManager()
                .getApplicationLabel(info).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    @PluginMethod
    public void getUsageReport(PluginCall call) {
        try {
        int days = call.getInt("days", 1);
        UsageStatsManager usm = (UsageStatsManager) getContext()
            .getSystemService(Context.USAGE_STATS_SERVICE);
        long end = System.currentTimeMillis();
        long start = end - (long) days * 24 * 60 * 60 * 1000;
        Map<String, Long> byPackage = new HashMap<>();
        List<UsageStats> stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY, start, end);
        if (stats != null) {
            for (UsageStats s : stats) {
                if (s.getTotalTimeInForeground() > 0) {
                    Long cur = byPackage.get(s.getPackageName());
                    byPackage.put(s.getPackageName(),
                        (cur == null ? 0 : cur) + s.getTotalTimeInForeground());
                }
            }
        }
        List<Map.Entry<String, Long>> entries =
            new ArrayList<>(byPackage.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, Long>>() {
            @Override public int compare(Map.Entry<String, Long> a,
                    Map.Entry<String, Long> b) {
                return Long.compare(b.getValue(), a.getValue());
            }
        });
        JSArray arr = new JSArray();
        int count = 0;
        for (Map.Entry<String, Long> e : entries) {
            if (count++ >= 30) break;
            JSObject item = new JSObject();
            item.put("package", e.getKey());
            item.put("label", labelFor(e.getKey()));
            item.put("foregroundMs", e.getValue());
            arr.put(item);
        }
        JSObject ret = new JSObject();
        ret.put("apps", arr);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    private static class ScanEntry {
        String name; long size; String path; String kind;
        ScanEntry(String n, long s, String p, String k) {
            name = n; size = s; path = p; kind = k;
        }
    }

    @PluginMethod
    public void scanStorage(final PluginCall call) {
        try {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    List<ScanEntry> entries = new ArrayList<>();
                    Uri[] uris = {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI };
                    String[] kinds = { "images", "videos", "audio" };
                    for (int i = 0; i < uris.length; i++) {
                        Cursor cursor = getContext().getContentResolver().query(
                            uris[i],
                            new String[]{
                                MediaStore.MediaColumns.DISPLAY_NAME,
                                MediaStore.MediaColumns.SIZE,
                                MediaStore.MediaColumns.DATA },
                            null, null, null);
                        if (cursor != null) {
                            int nameIdx = cursor.getColumnIndex(
                                MediaStore.MediaColumns.DISPLAY_NAME);
                            int sizeIdx = cursor.getColumnIndex(
                                MediaStore.MediaColumns.SIZE);
                            int dataIdx = cursor.getColumnIndex(
                                MediaStore.MediaColumns.DATA);
                            while (cursor.moveToNext()) {
                                long size = sizeIdx >= 0
                                    ? cursor.getLong(sizeIdx) : 0;
                                if (size <= 0) continue;
                                entries.add(new ScanEntry(
                                    nameIdx >= 0 && cursor.getString(nameIdx) != null
                                        ? cursor.getString(nameIdx) : "?",
                                    size,
                                    dataIdx >= 0 && cursor.getString(dataIdx) != null
                                        ? cursor.getString(dataIdx) : "",
                                    kinds[i]));
                            }
                            cursor.close();
                        }
                    }
                    File downloads = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                    if (downloads != null) {
                        File[] files = downloads.listFiles();
                        if (files != null) {
                            for (File f : files) {
                                if (f.isFile() && f.length() > 0) {
                                    entries.add(new ScanEntry(f.getName(),
                                        f.length(), f.getAbsolutePath(),
                                        "downloads"));
                                }
                            }
                        }
                    }
                    Map<String, long[]> totalsMap = new HashMap<>();
                    for (ScanEntry e : entries) {
                        long[] t = totalsMap.get(e.kind);
                        if (t == null) { t = new long[2]; totalsMap.put(e.kind, t); }
                        t[0]++; t[1] += e.size;
                    }
                    JSObject totals = new JSObject();
                    for (Map.Entry<String, long[]> e : totalsMap.entrySet()) {
                        JSObject t = new JSObject();
                        t.put("count", e.getValue()[0]);
                        t.put("bytes", e.getValue()[1]);
                        totals.put(e.getKey(), t);
                    }
                    Collections.sort(entries, new Comparator<ScanEntry>() {
                        @Override public int compare(ScanEntry a, ScanEntry b) {
                            return Long.compare(b.size, a.size);
                        }
                    });
                    JSArray large = new JSArray();
                    for (int i = 0; i < Math.min(20, entries.size()); i++) {
                        ScanEntry e = entries.get(i);
                        JSObject o = new JSObject();
                        o.put("name", e.name); o.put("size", e.size);
                        o.put("path", e.path); o.put("kind", e.kind);
                        large.put(o);
                    }
                    Map<String, List<ScanEntry>> groups = new HashMap<>();
                    for (ScanEntry e : entries) {
                        String key = e.size + "|" + e.name.toLowerCase();
                        List<ScanEntry> list = groups.get(key);
                        if (list == null) {
                            list = new ArrayList<>();
                            groups.put(key, list);
                        }
                        list.add(e);
                    }
                    List<List<ScanEntry>> dups = new ArrayList<>();
                    for (List<ScanEntry> list : groups.values()) {
                        if (list.size() > 1) dups.add(list);
                    }
                    Collections.sort(dups,
                        new Comparator<List<ScanEntry>>() {
                            @Override public int compare(
                                    List<ScanEntry> a, List<ScanEntry> b) {
                                return Long.compare(
                                    b.get(0).size * b.size(),
                                    a.get(0).size * a.size());
                            }
                        });
                    JSArray dupGroups = new JSArray();
                    for (int i = 0; i < Math.min(20, dups.size()); i++) {
                        List<ScanEntry> list = dups.get(i);
                        JSObject g = new JSObject();
                        g.put("name", list.get(0).name);
                        g.put("size", list.get(0).size);
                        g.put("count", list.size());
                        JSArray paths = new JSArray();
                        for (ScanEntry e : list) paths.put(e.path);
                        g.put("paths", paths);
                        dupGroups.put(g);
                    }
                    StatFs stat = new StatFs(
                        Environment.getDataDirectory().getPath());
                    JSObject ret = new JSObject();
                    ret.put("totals", totals);
                    ret.put("largeFiles", large);
                    ret.put("duplicates", dupGroups);
                    ret.put("fileCount", entries.size());
                    ret.put("storageFreeBytes", stat.getAvailableBytes());
                    ret.put("storageTotalBytes", stat.getTotalBytes());
                    call.resolve(ret);
                } catch (Exception e) {
                    call.reject("scan failed: " + e.getMessage());
                }
            }
        }).start();
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getNotifications(PluginCall call) {
        try {
        SharedPreferences prefs = getContext().getSharedPreferences(
            "jarvis_notifications", Context.MODE_PRIVATE);
        String raw = prefs.getString("items", "[]");
        JSObject ret = new JSObject();
        try {
            ret.put("items", new JSArray(raw == null ? "[]" : raw));
        } catch (JSONException e) {
            ret.put("items", new JSArray());
        }
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void clearNotifications(PluginCall call) {
        try {
        getContext().getSharedPreferences(
            "jarvis_notifications", Context.MODE_PRIVATE)
            .edit().putString("items", "[]").apply();
        JSObject ret = new JSObject();
        ret.put("cleared", true);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void setFocusLock(PluginCall call) {
        try {
        long until = call.getLong("untilMillis", 0L);
        JSArray blocked = call.getArray("blockedPackages");
        List<String> list = new ArrayList<>();
        if (blocked != null) {
            for (int i = 0; i < blocked.length(); i++) {
                try { list.add(blocked.getString(i)); }
                catch (JSONException ignored) { }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(list.get(i));
        }
        getContext().getSharedPreferences("jarvis_focus", Context.MODE_PRIVATE)
            .edit().putLong("lockUntil", until)
            .putString("blocked", sb.toString()).apply();
        JSObject ret = new JSObject();
        ret.put("lockUntil", until);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void setEmergencyPass(PluginCall call) {
        try {
        int minutes = call.getInt("minutes", 3);
        long until = System.currentTimeMillis() + (long) minutes * 60 * 1000;
        getContext().getSharedPreferences("jarvis_focus", Context.MODE_PRIVATE)
            .edit().putLong("passUntil", until).apply();
        JSObject ret = new JSObject();
        ret.put("passUntil", until);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getFocusState(PluginCall call) {
        try {
        SharedPreferences prefs = getContext().getSharedPreferences(
            "jarvis_focus", Context.MODE_PRIVATE);
        JSObject ret = new JSObject();
        ret.put("lockUntil", prefs.getLong("lockUntil", 0));
        ret.put("passUntil", prefs.getLong("passUntil", 0));
        String blocked = prefs.getString("blocked", "");
        ret.put("blocked", blocked == null ? "" : blocked);
        String last = prefs.getString("lastBlocked", "");
        ret.put("lastBlocked", last == null ? "" : last);
        ret.put("lastBlockedAt", prefs.getLong("lastBlockedAt", 0));
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getLocation(PluginCall call) {
        try {
        try {
            LocationManager lm = (LocationManager) getContext()
                .getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            String[] providers = {
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER };
            for (String provider : providers) {
                Location loc = null;
                try { loc = lm.getLastKnownLocation(provider); }
                catch (Exception ignored) { }
                if (loc != null && (best == null || loc.getTime() > best.getTime()))
                    best = loc;
            }
            if (best == null) { call.reject("no location yet"); return; }
            JSObject ret = new JSObject();
            ret.put("lat", best.getLatitude());
            ret.put("lng", best.getLongitude());
            ret.put("at", best.getTime());
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("location failed: " + e.getMessage());
        }
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getNetworkUsage(PluginCall call) {
        try {
        int days = call.getInt("days", 1);
        try {
            NetworkStatsManager nsm = (NetworkStatsManager) getContext()
                .getSystemService(Context.NETWORK_STATS_SERVICE);
            long end = System.currentTimeMillis();
            long start = end - (long) days * 24 * 60 * 60 * 1000;
            JSObject ret = new JSObject();
            ret.put("wifiBytes", totalFor(nsm, ConnectivityManager.TYPE_WIFI, start, end));
            ret.put("mobileBytes", totalFor(nsm, ConnectivityManager.TYPE_MOBILE, start, end));
            Map<Integer, Long> perApp = new HashMap<>();
            int[] types = {
                ConnectivityManager.TYPE_WIFI,
                ConnectivityManager.TYPE_MOBILE };
            for (int type : types) {
                NetworkStats stats = nsm.querySummary(type, null, start, end);
                NetworkStats.Bucket bucket = new NetworkStats.Bucket();
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket);
                    long bytes = bucket.getRxBytes() + bucket.getTxBytes();
                    if (bytes > 0) {
                        Long cur = perApp.get(bucket.getUid());
                        perApp.put(bucket.getUid(),
                            (cur == null ? 0 : cur) + bytes);
                    }
                }
                stats.close();
            }
            List<Map.Entry<Integer, Long>> entries =
                new ArrayList<>(perApp.entrySet());
            Collections.sort(entries,
                new Comparator<Map.Entry<Integer, Long>>() {
                    @Override public int compare(
                            Map.Entry<Integer, Long> a,
                            Map.Entry<Integer, Long> b) {
                        return Long.compare(b.getValue(), a.getValue());
                    }
                });
            JSArray arr = new JSArray();
            int count = 0;
            for (Map.Entry<Integer, Long> e : entries) {
                if (count++ >= 20) break;
                String[] pkgs = getContext().getPackageManager()
                    .getPackagesForUid(e.getKey());
                String pkg = pkgs != null && pkgs.length > 0
                    ? pkgs[0] : "uid:" + e.getKey();
                JSObject item = new JSObject();
                item.put("package", pkg);
                item.put("label", labelFor(pkg));
                item.put("bytes", e.getValue());
                arr.put(item);
            }
            ret.put("perApp", arr);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("network usage failed (usage access lagbe): "
                + e.getMessage());
        }
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    private long totalFor(NetworkStatsManager nsm, int type,
            long start, long end) throws Exception {
        NetworkStats.Bucket bucket =
            nsm.querySummaryForDevice(type, null, start, end);
        return bucket != null ? bucket.getRxBytes() + bucket.getTxBytes() : 0;
    }

    @PluginMethod
    public void getContacts(final PluginCall call) {
        try {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    JSArray arr = new JSArray();
                    Cursor cursor = getContext().getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER },
                        null, null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                            + " ASC");
                    Set<String> seen = new HashSet<>();
                    if (cursor != null) {
                        while (cursor.moveToNext() && arr.length() < 300) {
                            String name = cursor.getString(0);
                            String number = cursor.getString(1);
                            if (name == null || number == null) continue;
                            if (!seen.add(name + number)) continue;
                            JSObject item = new JSObject();
                            item.put("name", name);
                            item.put("number", number);
                            arr.put(item);
                        }
                        cursor.close();
                    }
                    JSObject ret = new JSObject();
                    ret.put("contacts", arr);
                    call.resolve(ret);
                } catch (Exception e) {
                    call.reject("contacts failed: " + e.getMessage());
                }
            }
        }).start();
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void callNumber(PluginCall call) {
        try {
        String number = call.getString("number");
        if (number == null) { call.reject("number required"); return; }
        Intent intent = new Intent(Intent.ACTION_DIAL,
            Uri.parse("tel:" + number));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(intent);
        JSObject ret = new JSObject();
        ret.put("dialing", number);
        call.resolve(ret);
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }

    @PluginMethod
    public void getInstalledApps(final PluginCall call) {
        try {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    UsageStatsManager usm = (UsageStatsManager) getContext()
                        .getSystemService(Context.USAGE_STATS_SERVICE);
                    long end = System.currentTimeMillis();
                    Map<String, Long> lastUsed = new HashMap<>();
                    List<UsageStats> stats = usm.queryUsageStats(
                        UsageStatsManager.INTERVAL_DAILY,
                        end - 30L * 24 * 3600 * 1000, end);
                    if (stats != null) {
                        for (UsageStats s : stats) {
                            Long cur = lastUsed.get(s.getPackageName());
                            if (cur == null || s.getLastTimeUsed() > cur) {
                                lastUsed.put(s.getPackageName(),
                                    s.getLastTimeUsed());
                            }
                        }
                    }
                    JSArray arr = new JSArray();
                    List<ApplicationInfo> apps = getContext()
                        .getPackageManager().getInstalledApplications(0);
                    for (ApplicationInfo info : apps) {
                        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                            continue;
                        JSObject item = new JSObject();
                        item.put("package", info.packageName);
                        item.put("label", getContext().getPackageManager()
                            .getApplicationLabel(info).toString());
                        Long lu = lastUsed.get(info.packageName);
                        item.put("lastUsed", lu == null ? 0 : lu);
                        arr.put(item);
                    }
                    JSObject ret = new JSObject();
                    ret.put("apps", arr);
                    call.resolve(ret);
                } catch (Exception e) {
                    call.reject("installed apps failed: " + e.getMessage());
                }
            }
        }).start();
    
        } catch (Throwable t) { try { call.reject(String.valueOf(t)); } catch (Throwable ignored) {} }
    }
}
