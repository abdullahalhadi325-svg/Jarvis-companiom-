package com.hadi.jarvis;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Trampoline launched via full-screen intent notification from the
 *  background service — activity context can start the target app
 *  where a Service context is blocked (Android 10+ BAL / Huawei). */
public class CommandActivity extends Activity {
    private static volatile String lastPkg = "";
    private static volatile long lastAt = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            String pkg = getIntent() != null ? getIntent().getStringExtra("pkg") : null;
            if (pkg != null && !pkg.isEmpty()) {
                long now = System.currentTimeMillis();
                if (!(pkg.equals(lastPkg) && now - lastAt < 3000)) {
                    lastPkg = pkg; lastAt = now;
                    Intent in = getPackageManager().getLaunchIntentForPackage(pkg);
                    if (in != null) {
                        in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(in);
                    }
                }
            }
        } catch (Throwable ignored) {}
        finish();
    }
}
