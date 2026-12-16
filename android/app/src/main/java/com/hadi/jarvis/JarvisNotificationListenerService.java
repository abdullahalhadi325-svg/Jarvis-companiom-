package com.hadi.jarvis;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import org.json.JSONArray;
import org.json.JSONObject;

public class JarvisNotificationListenerService
        extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getPackageName().equals(getPackageName()))
            return;
        CharSequence titleCs =
            sbn.getNotification().extras.getCharSequence("android.title");
        CharSequence textCs =
            sbn.getNotification().extras.getCharSequence("android.text");
        String title = titleCs != null ? titleCs.toString() : "";
        String text = textCs != null ? textCs.toString() : "";
        if (title.trim().isEmpty() && text.trim().isEmpty()) return;
        try {
            android.content.SharedPreferences prefs =
                getSharedPreferences("jarvis_notifications", MODE_PRIVATE);
            JSONArray existing;
            try {
                existing = new JSONArray(prefs.getString("items", "[]"));
            } catch (Exception e) {
                existing = new JSONArray();
            }
            JSONObject item = new JSONObject();
            item.put("app", sbn.getPackageName());
            item.put("title", title);
            item.put("text", text);
            item.put("at", sbn.getPostTime());
            JSONArray out = new JSONArray();
            out.put(item);
            for (int i = 0; i < Math.min(existing.length(), 49); i++) {
                out.put(existing.get(i));
            }
            prefs.edit().putString("items", out.toString()).apply();
        } catch (Exception ignored) { }
    }
}
