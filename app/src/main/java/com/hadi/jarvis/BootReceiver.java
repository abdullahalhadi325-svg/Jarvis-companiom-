package com.hadi.jarvis;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restart background sync (and wake word if enabled) after reboot. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        try { JarvisService.startSync(c); } catch (Throwable ignored) {}
        try {
            if (Store.b(c, "wake_enabled", false)) WakeService.start(c);
        } catch (Throwable ignored) {}
    }
}
