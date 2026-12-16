package com.hadi.jarvis;

import android.Manifest;
import android.app.ActivityManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Real device facts, read live from the framework — nothing invented.
 * Anything permission-gated says so honestly instead of guessing.
 * Framework only, no AndroidX. API 29-safe with guards for newer APIs.
 */
public final class DeviceInfo {

    private DeviceInfo() {}

    // =========================================================================
    // summary
    // =========================================================================
    public static String summary(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("📱 ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");

        // Battery
        try {
            Intent bat = c.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int plugged = bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int temp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                int voltage = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
                int health = bat.getIntExtra(BatteryManager.EXTRA_HEALTH, 0);
                int pct = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
                sb.append("🔋 Battery: ").append(pct >= 0 ? pct + "%" : "জানা যায়নি");
                if (status == BatteryManager.BATTERY_STATUS_CHARGING) sb.append(" · charging");
                else if (status == BatteryManager.BATTERY_STATUS_FULL) sb.append(" · full");
                else if (status == BatteryManager.BATTERY_STATUS_DISCHARGING) sb.append(" · discharging");
                if (plugged == BatteryManager.BATTERY_PLUGGED_USB) sb.append(" (USB)");
                else if (plugged == BatteryManager.BATTERY_PLUGGED_AC) sb.append(" (AC)");
                else if (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS) sb.append(" (wireless)");
                if (temp > 0) sb.append(String.format(Locale.US, " · %.1f°C", temp / 10f));
                if (voltage > 0) sb.append(String.format(Locale.US, " · %.2fV", voltage / 1000f));
                sb.append(" · health: ").append(healthName(health)).append('\n');
            }
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null && Build.VERSION.SDK_INT >= 21) {
                long ua = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (ua != Long.MIN_VALUE && ua != 0) {
                    sb.append(String.format(Locale.US, "   current: %.0f mA%n", ua / 1000f));
                }
            }
        } catch (Exception e) {
            sb.append("🔋 Battery: পড়া যায়নি\n");
        }

        // Storage (internal data partition + shared storage if different)
        sb.append("💾 Storage: ").append(storageLine(Environment.getDataDirectory()));
        try {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null && !ext.getAbsolutePath()
                    .equals(Environment.getDataDirectory().getAbsolutePath())) {
                sb.append("\n   shared: ").append(storageLine(ext));
            }
        } catch (Exception ignored) {}
        sb.append('\n');

        // RAM
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                sb.append("🧠 RAM: ").append(human(mi.availMem)).append(" free / ")
                        .append(human(mi.totalMem)).append(" total");
                if (mi.lowMemory) sb.append(" · LOW MEMORY");
                sb.append('\n');
            }
        } catch (Exception ignored) {}

        // CPU + uptime
        sb.append("⚙️ CPU cores: ").append(Runtime.getRuntime().availableProcessors())
                .append(" · uptime: ").append(duration(SystemClock.elapsedRealtime()))
                .append('\n');

        // Network
        sb.append("🌐 Network: ").append(networkLine(c));
        return sb.toString();
    }

    private static String healthName(int h) {
        switch (h) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "over-voltage";
            case BatteryManager.BATTERY_HEALTH_COLD: return "cold";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "failure";
            default: return "unknown";
        }
    }

    private static String storageLine(File dir) {
        try {
            StatFs fs = new StatFs(dir.getAbsolutePath());
            long total = fs.getTotalBytes();
            long free = fs.getAvailableBytes();
            long used = total - free;
            int pct = total > 0 ? Math.round(used * 100f / total) : 0;
            return human(free) + " free / " + human(total) + " (" + pct + "% used)";
        } catch (Exception e) {
            return "পড়া যায়নি";
        }
    }

    private static String networkLine(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "জানা যায়নি";
            if (Build.VERSION.SDK_INT >= 23) {
                Network net = cm.getActiveNetwork();
                if (net == null) return "offline";
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps == null) return "offline";
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    String ssid = wifiSsid(c);
                    return "Wi-Fi" + (ssid != null ? " (" + ssid + ")" : "")
                            + (caps.hasCapability(
                                    NetworkCapabilities.NET_CAPABILITY_INTERNET)
                                    ? "" : " · no internet");
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    return "Mobile data";
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    return "Ethernet";
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "VPN";
                return "connected";
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return "offline";
            return ni.getTypeName() + (ni.getSubtypeName() != null
                    && !ni.getSubtypeName().isEmpty()
                    ? " (" + ni.getSubtypeName() + ")" : "");
        } catch (Exception e) {
            return "জানা যায়নি";
        }
    }

    private static String wifiSsid(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return null;
            WifiInfo info = wm.getConnectionInfo();
            if (info == null) return null;
            String ssid = info.getSSID();
            if (ssid == null || ssid.isEmpty()
                    || "<unknown ssid>".equals(ssid)) return null;
            return ssid.replace("\"", "");
        } catch (Exception e) {
            return null;
        }
    }

    // =========================================================================
    // usage — NetworkStats totals + per-app UsageStats / network
    // =========================================================================
    public static String usage(Context c) {
        StringBuilder sb = new StringBuilder();
        long now = System.currentTimeMillis();
        long dayAgo = now - 24L * 60 * 60 * 1000;
        long monthAgo = now - 30L * 24 * 60 * 60 * 1000;

        NetworkStatsManager nsm = null;
        if (Build.VERSION.SDK_INT >= 23) {
            nsm = (NetworkStatsManager) c.getSystemService(
                    Context.NETWORK_STATS_SERVICE);
        }
        if (nsm == null) {
            sb.append("Data usage এই Android version-এ পড়া যায় না।\n");
        } else {
            try {
                long[] wifiDay = deviceTotals(nsm, ConnectivityManager.TYPE_WIFI,
                        dayAgo, now);
                long[] mobDay = deviceTotals(nsm, ConnectivityManager.TYPE_MOBILE,
                        dayAgo, now);
                long[] wifiMon = deviceTotals(nsm, ConnectivityManager.TYPE_WIFI,
                        monthAgo, now);
                long[] mobMon = deviceTotals(nsm, ConnectivityManager.TYPE_MOBILE,
                        monthAgo, now);
                sb.append("📶 গত ২৪ ঘণ্টা — Wi-Fi: ").append(human(wifiDay[0] + wifiDay[1]))
                        .append(" (↓").append(human(wifiDay[0]))
                        .append(" ↑").append(human(wifiDay[1])).append(")")
                        .append(" · Mobile: ").append(human(mobDay[0] + mobDay[1]))
                        .append(" (↓").append(human(mobDay[0]))
                        .append(" ↑").append(human(mobDay[1])).append(")\n");
                sb.append("📶 গত ৩০ দিন — Wi-Fi: ").append(human(wifiMon[0] + wifiMon[1]))
                        .append(" · Mobile: ").append(human(mobMon[0] + mobMon[1]))
                        .append('\n');
            } catch (SecurityException e) {
                sb.append("📶 Data usage পড়তে Usage access permission লাগবে "
                        + "(Permissions থেকে দাও)।\n");
            } catch (Exception e) {
                sb.append("📶 Data usage পড়া যায়নি: ")
                        .append(e.getClass().getSimpleName()).append('\n');
            }
        }

        // Per-app foreground time, last 24h
        try {
            UsageStatsManager usm = (UsageStatsManager) c.getSystemService(
                    Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                List<UsageStats> stats = usm.queryUsageStats(
                        UsageStatsManager.INTERVAL_DAILY, dayAgo, now);
                Map<String, Long> fg = new HashMap<>();
                if (stats != null) {
                    for (UsageStats u : stats) {
                        if (u.getTotalTimeInForeground() <= 0) continue;
                        Long prev = fg.get(u.getPackageName());
                        fg.put(u.getPackageName(),
                                (prev == null ? 0L : prev)
                                        + u.getTotalTimeInForeground());
                    }
                }
                if (fg.isEmpty()) {
                    sb.append("\n⏱️ App usage: কোনো data নেই — Usage access "
                            + "permission দেওয়া আছে তো?\n");
                } else {
                    List<Map.Entry<String, Long>> rows =
                            new ArrayList<>(fg.entrySet());
                    Collections.sort(rows, new Comparator<Map.Entry<String, Long>>() {
                        @Override public int compare(Map.Entry<String, Long> a,
                                                     Map.Entry<String, Long> b) {
                            return Long.compare(b.getValue(), a.getValue());
                        }
                    });
                    sb.append("\n⏱️ গত ২৪ ঘণ্টায় সবচেয়ে বেশি ব্যবহৃত app:\n");
                    int shown = 0;
                    for (Map.Entry<String, Long> r : rows) {
                        if (shown++ >= 10) break;
                        sb.append("  ").append(shown).append(". ")
                                .append(appLabel(c, r.getKey()))
                                .append(" — ").append(duration(r.getValue()))
                                .append('\n');
                    }
                }
            }
        } catch (Exception e) {
            sb.append("\n⏱️ App usage পড়া যায়নি।\n");
        }

        // Per-app network, last 24h (wifi + mobile merged)
        if (nsm != null) {
            try {
                Map<Integer, Long> perUid = new HashMap<>();
                addPerUid(nsm, ConnectivityManager.TYPE_WIFI, dayAgo, now, perUid);
                addPerUid(nsm, ConnectivityManager.TYPE_MOBILE, dayAgo, now, perUid);
                if (!perUid.isEmpty()) {
                    List<Map.Entry<Integer, Long>> rows =
                            new ArrayList<>(perUid.entrySet());
                    Collections.sort(rows,
                            new Comparator<Map.Entry<Integer, Long>>() {
                                @Override public int compare(
                                        Map.Entry<Integer, Long> a,
                                        Map.Entry<Integer, Long> b) {
                                    return Long.compare(b.getValue(), a.getValue());
                                }
                            });
                    sb.append("\n📊 গত ২৪ ঘণ্টায় data খরচ (app অনুযায়ী):\n");
                    int shown = 0;
                    for (Map.Entry<Integer, Long> r : rows) {
                        if (r.getValue() <= 0) continue;
                        if (shown++ >= 10) break;
                        sb.append("  ").append(shown).append(". ")
                                .append(uidLabel(c, r.getKey()))
                                .append(" — ").append(human(r.getValue()))
                                .append('\n');
                    }
                }
            } catch (SecurityException ignored) {
                // Already explained above.
            } catch (Exception ignored) {}
        }
        return sb.toString().trim();
    }

    private static long[] deviceTotals(NetworkStatsManager nsm, int type,
                                       long start, long end) throws Exception {
        NetworkStats.Bucket bucket = nsm.querySummaryForDevice(type, null, start, end);
        if (bucket == null) return new long[]{0, 0};
        return new long[]{bucket.getRxBytes(), bucket.getTxBytes()};
    }

    private static void addPerUid(NetworkStatsManager nsm, int type,
                                  long start, long end,
                                  Map<Integer, Long> perUid) throws Exception {
        NetworkStats stats = nsm.querySummary(type, null, start, end);
        if (stats == null) return;
        try {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket);
                long bytes = bucket.getRxBytes() + bucket.getTxBytes();
                if (bytes <= 0) continue;
                Long prev = perUid.get(bucket.getUid());
                perUid.put(bucket.getUid(), (prev == null ? 0L : prev) + bytes);
            }
        } finally {
            stats.close();
        }
    }

    private static String appLabel(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    private static String uidLabel(Context c, int uid) {
        try {
            String[] pkgs = c.getPackageManager().getPackagesForUid(uid);
            if (pkgs != null && pkgs.length > 0) return appLabel(c, pkgs[0]);
        } catch (Exception ignored) {}
        if (uid == android.os.Process.SYSTEM_UID) return "Android System";
        return "uid " + uid;
    }

    // =========================================================================
    // contacts
    // =========================================================================
    public static String contacts(Context c) {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return "Contacts পড়তে Contacts permission লাগবে — Permissions থেকে দাও।";
        }
        StringBuilder sb = new StringBuilder();
        Set<String> seen = new HashSet<>();
        int count = 0;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (cur != null) {
                while (cur.moveToNext()) {
                    String name = cur.getString(0);
                    String number = cur.getString(1);
                    if (name == null) name = "(নাম নেই)";
                    if (number == null) number = "";
                    String key = name.toLowerCase(Locale.US) + "|"
                            + number.replaceAll("[^0-9+]", "");
                    if (!seen.add(key)) continue;
                    count++;
                    if (count <= 200) {
                        sb.append(count).append(". ").append(name);
                        if (!number.isEmpty()) sb.append(" — ").append(number);
                        sb.append('\n');
                    }
                }
            }
        } catch (SecurityException e) {
            return "Contacts permission নেই — Permissions থেকে দাও।";
        } catch (Exception e) {
            return "Contacts পড়া যায়নি: " + e.getClass().getSimpleName();
        } finally {
            if (cur != null) cur.close();
        }
        if (count == 0) return "কোনো contact পাওয়া যায়নি।";
        String head = "👥 মোট " + count + "টা contact"
                + (count > 200 ? " (প্রথম ২০০টা দেখাচ্ছি)" : "") + ":\n";
        return head + sb.toString().trim();
    }

    // =========================================================================
    // organizer — MediaStore + Downloads, duplicates by size+name
    // =========================================================================
    private static final class FileRow {
        String name;
        long size;
        String where;
        FileRow(String name, long size, String where) {
            this.name = name; this.size = size; this.where = where;
        }
    }

    public static String organizer(Context c) {
        StringBuilder sb = new StringBuilder();
        List<FileRow> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // MediaStore collections
        collectMedia(c, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                "Images", sb, all, seen);
        collectMedia(c, MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                "Videos", sb, all, seen);
        collectMedia(c, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                "Audio", sb, all, seen);
        if (Build.VERSION.SDK_INT >= 29) {
            collectMedia(c, MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "Downloads (MediaStore)", sb, all, seen);
        }

        // Downloads folder on disk (works when storage access allows)
        int dlFiles = 0;
        long dlBytes = 0;
        try {
            File dl = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            if (dl != null && dl.isDirectory()) {
                File[] files = dl.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (!f.isFile()) continue;
                        dlFiles++;
                        dlBytes += f.length();
                        String key = f.getName().toLowerCase(Locale.US)
                                + "|" + f.length();
                        // Skip files MediaStore Downloads already listed.
                        if (!seen.contains(key)) {
                            seen.add(key);
                            all.add(new FileRow(f.getName(), f.length(), "Downloads"));
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        if (dlFiles > 0) {
            sb.append("📥 Downloads folder: ").append(dlFiles).append("টা file, ")
                    .append(human(dlBytes)).append('\n');
        } else {
            sb.append("📥 Downloads folder সরাসরি পড়া যায়নি "
                    + "(storage permission / scoped storage) — "
                    + "উপরের MediaStore হিসাবটাই ভরসা।\n");
        }

        if (all.isEmpty()) {
            sb.append("\nকোনো file-এর হিসাব পাওয়া যায়নি। "
                    + "Storage permission দিলে আরও ভালো হিসাব পাবো।");
            return sb.toString().trim();
        }

        // Largest files
        List<FileRow> bySize = new ArrayList<>(all);
        Collections.sort(bySize, new Comparator<FileRow>() {
            @Override public int compare(FileRow a, FileRow b) {
                return Long.compare(b.size, a.size);
            }
        });
        sb.append("\n🐘 সবচেয়ে বড় file:\n");
        int shown = 0;
        for (FileRow r : bySize) {
            if (shown++ >= 10) break;
            sb.append("  ").append(r.name).append(" — ").append(human(r.size))
                    .append(" (").append(r.where).append(")\n");
        }

        // Duplicates: same name (case-insensitive) + same size
        Map<String, List<FileRow>> groups = new HashMap<>();
        for (FileRow r : all) {
            if (r.size <= 0) continue;
            String key = r.name.toLowerCase(Locale.US) + "|" + r.size;
            List<FileRow> g = groups.get(key);
            if (g == null) {
                g = new ArrayList<>();
                groups.put(key, g);
            }
            g.add(r);
        }
        List<List<FileRow>> dupes = new ArrayList<>();
        long wasted = 0;
        for (List<FileRow> g : groups.values()) {
            if (g.size() > 1) {
                dupes.add(g);
                wasted += g.get(0).size * (g.size() - 1);
            }
        }
        if (dupes.isEmpty()) {
            sb.append("\n♻️ Duplicate (একই নাম + একই size) পাওয়া যায়নি।");
        } else {
            Collections.sort(dupes, new Comparator<List<FileRow>>() {
                @Override public int compare(List<FileRow> a, List<FileRow> b) {
                    return Long.compare(b.get(0).size, a.get(0).size);
                }
            });
            sb.append("\n♻️ সম্ভাব্য duplicate: ").append(dupes.size())
                    .append("টা group, বাড়তি প্রায় ").append(human(wasted))
                    .append(" জায়গা খাচ্ছে:\n");
            int dShown = 0;
            for (List<FileRow> g : dupes) {
                if (dShown++ >= 15) break;
                sb.append("  ").append(g.get(0).name).append(" ×").append(g.size())
                        .append(" — প্রতিটা ").append(human(g.get(0).size))
                        .append(" (");
                for (int k = 0; k < g.size(); k++) {
                    if (k > 0) sb.append(", ");
                    sb.append(g.get(k).where);
                }
                sb.append(")\n");
            }
            sb.append("মুছতে চাইলে নিজে check করে মুছো — আমি auto-delete করি না।");
        }
        return sb.toString().trim();
    }

    private static void collectMedia(Context c, android.net.Uri uri, String label,
                                     StringBuilder sb, List<FileRow> all,
                                     Set<String> seen) {
        int count = 0;
        long bytes = 0;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.SIZE},
                    null, null, MediaStore.MediaColumns.SIZE + " DESC");
            if (cur != null) {
                while (cur.moveToNext()) {
                    String name = cur.getString(0);
                    long size = cur.getLong(1);
                    if (name == null) name = "(নাম নেই)";
                    count++;
                    bytes += Math.max(0L, size);
                    // Keep the biggest rows for largest/dupe analysis without
                    // holding a whole gallery in memory.
                    if (all.size() < 4000) {
                        // Keep true duplicates (same name+size twice) so the
                        // duplicate scan below can see them; only remember
                        // Downloads rows to dedupe against the folder scan.
                        if (label.startsWith("Downloads")) {
                            seen.add(name.toLowerCase(Locale.US) + "|" + size);
                        }
                        all.add(new FileRow(name, size, label));
                    }
                }
            }
            sb.append("🗂️ ").append(label).append(": ").append(count)
                    .append("টা, ").append(human(bytes)).append('\n');
        } catch (SecurityException e) {
            sb.append("🗂️ ").append(label)
                    .append(": permission নেই, পড়া যায়নি।\n");
        } catch (Exception e) {
            sb.append("🗂️ ").append(label).append(": পড়া যায়নি।\n");
        } finally {
            if (cur != null) cur.close();
        }
    }

    // ---- Formatting ------------------------------------------------------------

    public static String human(long bytes) {
        if (bytes < 0) bytes = 0;
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024.0;
            u++;
        }
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s",
                v, units[u]);
    }

    public static String duration(long millis) {
        long sec = millis / 1000;
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        if (h > 0) return m > 0 ? h + "h " + m + "m" : h + "h";
        if (m > 0) return m + "m";
        return sec + "s";
    }
}
