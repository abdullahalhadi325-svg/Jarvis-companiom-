package com.hadi.jarvis

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.location.LocationManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.net.ConnectivityManager as CM2
import android.provider.ContactsContract
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * JarvisNative — real device state and actions for the web UI.
 * Permission states are read from Android itself, never faked:
 * the UI shows granted only when the system says so.
 */
@CapacitorPlugin(name = "JarvisNative")
class JarvisNativePlugin : Plugin() {

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    private fun accessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.startsWith(context.packageName + "/") }
    }

    private fun usageAccessEnabled(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @PluginMethod
    fun getPermissionStates(call: PluginCall) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val ret = JSObject()
        ret.put("mic", granted(Manifest.permission.RECORD_AUDIO))
        ret.put(
            "notifications",
            NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
        )
        ret.put("accessibility", accessibilityEnabled())
        ret.put("usage", usageAccessEnabled())
        ret.put("overlay", Settings.canDrawOverlays(context))
        ret.put(
            "alarms",
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                alarm.canScheduleExactAlarms() else true
        )
        ret.put("battery", pm.isIgnoringBatteryOptimizations(context.packageName))
        ret.put(
            "media",
            if (Build.VERSION.SDK_INT >= 33)
                granted("android.permission.READ_MEDIA_IMAGES")
            else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        )
        ret.put("location", granted(Manifest.permission.ACCESS_FINE_LOCATION))
        ret.put("camera", granted(Manifest.permission.CAMERA))
        call.resolve(ret)
    }

    @PluginMethod
    fun requestPermission(call: PluginCall) {
        val name = call.getString("name") ?: return call.reject("name required")
        val pkgUri = Uri.parse("package:" + context.packageName)
        fun openSettings(action: String, withUri: Boolean = true) {
            val intent = Intent(action)
            if (withUri) intent.data = pkgUri
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        fun runtime(vararg permissions: String) {
            ActivityCompat.requestPermissions(activity, permissions, 7101)
        }
        when (name) {
            "mic" -> runtime(Manifest.permission.RECORD_AUDIO)
            "camera" -> runtime(Manifest.permission.CAMERA)
            "location" -> runtime(Manifest.permission.ACCESS_FINE_LOCATION)
            "contacts" -> runtime(Manifest.permission.READ_CONTACTS)
            "media" -> runtime(
                if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES"
                else Manifest.permission.READ_EXTERNAL_STORAGE
            )
            "notifications" ->
                openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, false)
            "accessibility" ->
                openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, false)
            "usage" -> openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            "overlay" -> openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            "alarms" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                }
            }
            "battery" -> openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            else -> return call.reject("unknown permission: $name")
        }
        val ret = JSObject()
        ret.put("opened", name)
        call.resolve(ret)
    }

    @PluginMethod
    fun getDeviceStatus(call: PluginCall) {
        val batteryIntent = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val stat = StatFs(Environment.getDataDirectory().path)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        var network = "offline"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (caps != null) {
            network = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                else -> "online"
            }
        }
        val ret = JSObject()
        ret.put("batteryPercent", if (level >= 0) level * 100 / scale else -1)
        ret.put(
            "charging",
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        )
        ret.put("storageFreeBytes", stat.availableBytes)
        ret.put("storageTotalBytes", stat.totalBytes)
        ret.put("network", network)
        ret.put("androidVersion", Build.VERSION.RELEASE)
        ret.put("sdkInt", Build.VERSION.SDK_INT)
        ret.put("model", Build.MODEL)
        call.resolve(ret)
    }

    @PluginMethod
    fun openApp(call: PluginCall) {
        val target = (call.getString("app") ?: "").lowercase()
        val packages = mapOf(
            "facebook" to "com.facebook.katana",
            "messenger" to "com.facebook.orca",
            "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android",
            "telegram" to "org.telegram.messenger",
            "youtube" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "drive" to "com.google.android.apps.docs",
            "calendar" to "com.google.android.calendar",
            "clock" to "com.google.android.deskclock"
        )
        val intent: Intent? = when (target) {
            "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            "gallery" -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("content://media/internal/images/media")
            )
            "contacts" -> Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/"))
            else -> packages[target]?.let {
                context.packageManager.getLaunchIntentForPackage(it)
            } ?: context.packageManager.getLaunchIntentForPackage(target)
        }
        if (intent == null) {
            call.reject("app not found: $target")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        val ret = JSObject()
        ret.put("opened", target)
        call.resolve(ret)
    }

    @PluginMethod
    fun setTorch(call: PluginCall) {
        val on = call.getBoolean("on") ?: true
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return call.reject("no flashlight on this device")
            cm.setTorchMode(cameraId, on)
            val ret = JSObject()
            ret.put("on", on)
            call.resolve(ret)
        } catch (e: Exception) {
            call.reject("torch failed: ${e.message}")
        }
    }

    /** Models live in app-private storage, downloaded on demand, never in the APK. */
    private fun modelsDir(): File =
        File(context.filesDir, "models").apply { mkdirs() }

    @PluginMethod
    fun listModels(call: PluginCall) {
        val ret = JSObject()
        val arr = com.getcapacitor.JSArray()
        modelsDir().listFiles()?.forEach { f ->
            val item = JSObject()
            item.put("file", f.name)
            item.put("bytes", f.length())
            arr.put(item)
        }
        ret.put("models", arr)
        call.resolve(ret)
    }

    @PluginMethod
    fun downloadModel(call: PluginCall) {
        val url = call.getString("url") ?: return call.reject("url required")
        val file = call.getString("file") ?: return call.reject("file required")
        val expectedSha = call.getString("sha256")
        Thread {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 30000
                conn.readTimeout = 60000
                conn.connect()
                val total = conn.contentLengthLong
                val dest = File(modelsDir(), file)
                val tmp = File(modelsDir(), "$file.part")
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            val pct = if (total > 0) (done * 100 / total).toInt() else -1
                            if (pct != lastPct) {
                                lastPct = pct
                                val data = JSObject()
                                data.put("file", file)
                                data.put("percent", pct)
                                data.put("bytes", done)
                                data.put("totalBytes", total)
                                notifyListeners("modelDownloadProgress", data)
                            }
                        }
                    }
                }
                if (!expectedSha.isNullOrEmpty()) {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    tmp.inputStream().use { ins ->
                        val buf = ByteArray(64 * 1024)
                        while (true) { val r = ins.read(buf); if (r < 0) break; digest.update(buf, 0, r) }
                    }
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expectedSha, ignoreCase = true)) {
                        tmp.delete()
                        call.reject("sha256 mismatch for $file")
                        return@Thread
                    }
                }
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
                val ret = JSObject()
                ret.put("file", file)
                ret.put("bytes", dest.length())
                call.resolve(ret)
            } catch (e: Exception) {
                call.reject("download failed: ${e.message}")
            }
        }.start()
    }

    @PluginMethod
    fun deleteModel(call: PluginCall) {
        val file = call.getString("file") ?: return call.reject("file required")
        val deleted = File(modelsDir(), file).delete()
        val ret = JSObject()
        ret.put("deleted", deleted)
        call.resolve(ret)
    }

    // ---------- reminders (exact alarms) ----------
    private fun reminderIntent(id: Int, title: String, body: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
        intent.putExtra("id", id)
        intent.putExtra("title", title)
        intent.putExtra("body", body)
        return PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @PluginMethod
    fun scheduleReminder(call: PluginCall) {
        val id = call.getInt("id") ?: return call.reject("id required")
        val title = call.getString("title") ?: "Jarvis"
        val body = call.getString("body") ?: ""
        val atMillis = call.getLong("atMillis") ?: return call.reject("atMillis required")
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            alarm.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, atMillis, reminderIntent(id, title, body)
            )
        } catch (e: SecurityException) {
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, atMillis, reminderIntent(id, title, body)
            )
        }
        val ret = JSObject(); ret.put("scheduled", id); call.resolve(ret)
    }

    @PluginMethod
    fun cancelReminder(call: PluginCall) {
        val id = call.getInt("id") ?: return call.reject("id required")
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(reminderIntent(id, "", ""))
        val ret = JSObject(); ret.put("cancelled", id); call.resolve(ret)
    }

    // ---------- usage report ----------
    @PluginMethod
    fun getUsageReport(call: PluginCall) {
        val days = call.getInt("days") ?: 1
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - days.toLong() * 24 * 60 * 60 * 1000
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
        val byPackage = mutableMapOf<String, Long>()
        stats?.forEach {
            if (it.totalTimeInForeground > 0) {
                byPackage[it.packageName] =
                    (byPackage[it.packageName] ?: 0) + it.totalTimeInForeground
            }
        }
        val arr = com.getcapacitor.JSArray()
        byPackage.entries.sortedByDescending { it.value }.take(30).forEach { (pkg, ms) ->
            val label = try {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(info).toString()
            } catch (e: Exception) { pkg }
            val item = JSObject()
            item.put("package", pkg)
            item.put("label", label)
            item.put("foregroundMs", ms)
            arr.put(item)
        }
        val ret = JSObject(); ret.put("apps", arr); call.resolve(ret)
    }

    // ---------- storage organizer scan ----------
    @PluginMethod
    fun scanStorage(call: PluginCall) {
        Thread {
            try {
                data class Entry(val name: String, val size: Long, val path: String, val kind: String)
                val entries = mutableListOf<Entry>()
                val collections = listOf(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "images",
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "videos",
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "audio"
                )
                for ((uri, kind) in collections) {
                    val cursor = context.contentResolver.query(
                        uri,
                        arrayOf(
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.SIZE,
                            MediaStore.MediaColumns.DATA
                        ),
                        null, null, null
                    )
                    cursor?.use {
                        val nameIdx = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        val sizeIdx = it.getColumnIndex(MediaStore.MediaColumns.SIZE)
                        val dataIdx = it.getColumnIndex(MediaStore.MediaColumns.DATA)
                        while (it.moveToNext()) {
                            val size = if (sizeIdx >= 0) it.getLong(sizeIdx) else 0
                            if (size <= 0) continue
                            entries.add(
                                Entry(
                                    if (nameIdx >= 0) it.getString(nameIdx) ?: "?" else "?",
                                    size,
                                    if (dataIdx >= 0) it.getString(dataIdx) ?: "" else "",
                                    kind
                                )
                            )
                        }
                    }
                }
                // Downloads folder (non-media files live here)
                val downloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                downloads?.listFiles()?.forEach { f ->
                    if (f.isFile && f.length() > 0) {
                        entries.add(Entry(f.name, f.length(), f.absolutePath, "downloads"))
                    }
                }
                val totals = JSObject()
                entries.groupBy { it.kind }.forEach { (kind, list) ->
                    val t = JSObject()
                    t.put("count", list.size)
                    t.put("bytes", list.sumOf { it.size })
                    totals.put(kind, t)
                }
                fun entryJson(e: Entry): JSObject {
                    val o = JSObject()
                    o.put("name", e.name); o.put("size", e.size)
                    o.put("path", e.path); o.put("kind", e.kind)
                    return o
                }
                val large = com.getcapacitor.JSArray()
                entries.sortedByDescending { it.size }.take(20)
                    .forEach { large.put(entryJson(it)) }
                val dupGroups = com.getcapacitor.JSArray()
                entries.groupBy { it.size to it.name.lowercase() }
                    .filter { it.value.size > 1 }
                    .entries.sortedByDescending { it.key.first * it.value.size }
                    .take(20)
                    .forEach { (_, list) ->
                        val g = JSObject()
                        g.put("name", list.first().name)
                        g.put("size", list.first().size)
                        g.put("count", list.size)
                        val paths = com.getcapacitor.JSArray()
                        list.forEach { paths.put(it.path) }
                        g.put("paths", paths)
                        dupGroups.put(g)
                    }
                val stat = StatFs(Environment.getDataDirectory().path)
                val ret = JSObject()
                ret.put("totals", totals)
                ret.put("largeFiles", large)
                ret.put("duplicates", dupGroups)
                ret.put("fileCount", entries.size)
                ret.put("storageFreeBytes", stat.availableBytes)
                ret.put("storageTotalBytes", stat.totalBytes)
                call.resolve(ret)
            } catch (e: Exception) {
                call.reject("scan failed: ${e.message}")
            }
        }.start()
    }

    // ---------- notification digest ----------
    @PluginMethod
    fun getNotifications(call: PluginCall) {
        val prefs = context.getSharedPreferences("jarvis_notifications", Context.MODE_PRIVATE)
        val raw = prefs.getString("items", "[]") ?: "[]"
        val ret = JSObject()
        ret.put("items", com.getcapacitor.JSArray(raw))
        call.resolve(ret)
    }

    @PluginMethod
    fun clearNotifications(call: PluginCall) {
        context.getSharedPreferences("jarvis_notifications", Context.MODE_PRIVATE)
            .edit().putString("items", "[]").apply()
        val ret = JSObject(); ret.put("cleared", true); call.resolve(ret)
    }

    // ---------- focus lock ----------
    @PluginMethod
    fun setFocusLock(call: PluginCall) {
        val until = call.getLong("untilMillis") ?: 0L
        val blocked = call.getArray("blockedPackages")
        val list = mutableListOf<String>()
        if (blocked != null) {
            for (i in 0 until blocked.length()) list.add(blocked.getString(i))
        }
        context.getSharedPreferences("jarvis_focus", Context.MODE_PRIVATE)
            .edit()
            .putLong("lockUntil", until)
            .putString("blocked", list.joinToString(","))
            .apply()
        val ret = JSObject(); ret.put("lockUntil", until); call.resolve(ret)
    }

    @PluginMethod
    fun setEmergencyPass(call: PluginCall) {
        val minutes = call.getInt("minutes") ?: 3
        val until = System.currentTimeMillis() + minutes.toLong() * 60 * 1000
        context.getSharedPreferences("jarvis_focus", Context.MODE_PRIVATE)
            .edit().putLong("passUntil", until).apply()
        val ret = JSObject(); ret.put("passUntil", until); call.resolve(ret)
    }

    @PluginMethod
    fun getFocusState(call: PluginCall) {
        val prefs = context.getSharedPreferences("jarvis_focus", Context.MODE_PRIVATE)
        val ret = JSObject()
        ret.put("lockUntil", prefs.getLong("lockUntil", 0))
        ret.put("passUntil", prefs.getLong("passUntil", 0))
        ret.put("blocked", prefs.getString("blocked", "") ?: "")
        ret.put("lastBlocked", prefs.getString("lastBlocked", "") ?: "")
        ret.put("lastBlockedAt", prefs.getLong("lastBlockedAt", 0))
        call.resolve(ret)
    }

    // ---------- location (for prayer times) ----------
    @PluginMethod
    fun getLocation(call: PluginCall) {
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE)
                as LocationManager
            var best: android.location.Location? = null
            for (provider in listOf(
                LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER
            )) {
                @Suppress("MissingPermission")
                val loc = try { lm.getLastKnownLocation(provider) } catch (e: Exception) { null }
                if (loc != null && (best == null || loc.time > best.time)) best = loc
            }
            if (best == null) {
                call.reject("no location yet")
                return
            }
            val ret = JSObject()
            ret.put("lat", best.latitude)
            ret.put("lng", best.longitude)
            ret.put("at", best.time)
            call.resolve(ret)
        } catch (e: Exception) {
            call.reject("location failed: ${e.message}")
        }
    }

    // ---------- network data (wifi vs mobile MB) ----------
    @PluginMethod
    fun getNetworkUsage(call: PluginCall) {
        val days = call.getInt("days") ?: 1
        try {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE)
                as NetworkStatsManager
            val end = System.currentTimeMillis()
            val start = end - days.toLong() * 24 * 60 * 60 * 1000
            fun totalFor(type: Int): Long {
                var total = 0L
                val bucket = nsm.querySummaryForDevice(type, null, start, end)
                if (bucket != null) total = bucket.rxBytes + bucket.txBytes
                return total
            }
            val ret = JSObject()
            ret.put("wifiBytes", totalFor(CM2.TYPE_WIFI))
            ret.put("mobileBytes", totalFor(CM2.TYPE_MOBILE))
            // Per-app mobile+wifi combined (uid buckets)
            val perApp = mutableMapOf<Int, Long>()
            for (type in listOf(CM2.TYPE_WIFI, CM2.TYPE_MOBILE)) {
                val stats = nsm.querySummary(type, null, start, end)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val bytes = bucket.rxBytes + bucket.txBytes
                    if (bytes > 0) perApp[bucket.uid] = (perApp[bucket.uid] ?: 0) + bytes
                }
                stats.close()
            }
            val arr = com.getcapacitor.JSArray()
            perApp.entries.sortedByDescending { it.value }.take(20).forEach { (uid, bytes) ->
                val pkgs = context.packageManager.getPackagesForUid(uid)
                val pkg = pkgs?.firstOrNull() ?: "uid:$uid"
                val label = try {
                    val info = context.packageManager.getApplicationInfo(pkg, 0)
                    context.packageManager.getApplicationLabel(info).toString()
                } catch (e: Exception) { pkg }
                val item = JSObject()
                item.put("package", pkg); item.put("label", label); item.put("bytes", bytes)
                arr.put(item)
            }
            ret.put("perApp", arr)
            call.resolve(ret)
        } catch (e: Exception) {
            call.reject("network usage failed (usage access lagbe): ${e.message}")
        }
    }

    // ---------- contacts + call ----------
    @PluginMethod
    fun getContacts(call: PluginCall) {
        Thread {
            try {
                val arr = com.getcapacitor.JSArray()
                val cursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
                )
                val seen = mutableSetOf<String>()
                cursor?.use {
                    while (it.moveToNext() && arr.length() < 300) {
                        val name = it.getString(0) ?: continue
                        val number = it.getString(1) ?: continue
                        if (!seen.add(name + number)) continue
                        val item = JSObject()
                        item.put("name", name); item.put("number", number)
                        arr.put(item)
                    }
                }
                val ret = JSObject(); ret.put("contacts", arr); call.resolve(ret)
            } catch (e: Exception) {
                call.reject("contacts failed: ${e.message}")
            }
        }.start()
    }

    @PluginMethod
    fun callNumber(call: PluginCall) {
        val number = call.getString("number") ?: return call.reject("number required")
        // Dialer opens pre-filled; Hadi presses call — never silent dialing.
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        val ret = JSObject(); ret.put("dialing", number); call.resolve(ret)
    }

    // ---------- installed apps (unused-app suggestions) ----------
    @PluginMethod
    fun getInstalledApps(call: PluginCall) {
        Thread {
            try {
                val usm = context.getSystemService(Context.USAGE_STATS_SERVICE)
                    as UsageStatsManager
                val end = System.currentTimeMillis()
                val lastUsed = mutableMapOf<String, Long>()
                usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY, end - 30L * 24 * 3600 * 1000, end
                )?.forEach {
                    if (it.lastTimeUsed > (lastUsed[it.packageName] ?: 0)) {
                        lastUsed[it.packageName] = it.lastTimeUsed
                    }
                }
                val arr = com.getcapacitor.JSArray()
                context.packageManager.getInstalledApplications(0)
                    .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .forEach { info ->
                        val item = JSObject()
                        item.put("package", info.packageName)
                        item.put(
                            "label",
                            context.packageManager.getApplicationLabel(info).toString()
                        )
                        item.put("lastUsed", lastUsed[info.packageName] ?: 0)
                        arr.put(item)
                    }
                val ret = JSObject(); ret.put("apps", arr); call.resolve(ret)
            } catch (e: Exception) {
                call.reject("installed apps failed: ${e.message}")
            }
        }.start()
    }
}
