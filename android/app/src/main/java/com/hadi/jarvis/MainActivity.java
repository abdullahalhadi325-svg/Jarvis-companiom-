package com.hadi.jarvis;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        try { registerPlugin(JarvisNativePlugin.class); } catch (Throwable t) { android.util.Log.e("Jarvis", "plugin register failed", t); }
        super.onCreate(savedInstanceState);
    }
}
