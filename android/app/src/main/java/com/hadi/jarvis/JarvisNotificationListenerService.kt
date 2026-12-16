package com.hadi.jarvis

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stores the last 50 notifications locally (app-private prefs) so the
 * digest page can show them. Nothing leaves the phone from here;
 * Muse only ever receives summaries Hadi approves.
 */
class JarvisNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return
        val prefs = getSharedPreferences("jarvis_notifications", MODE_PRIVATE)
        val existing = try {
            JSONArray(prefs.getString("items", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val item = JSONObject()
        item.put("app", sbn.packageName)
        item.put("title", title)
        item.put("text", text)
        item.put("at", sbn.postTime)
        val out = JSONArray()
        out.put(item)
        for (i in 0 until minOf(existing.length(), 49)) out.put(existing.get(i))
        prefs.edit().putString("items", out.toString()).apply()
    }
}
