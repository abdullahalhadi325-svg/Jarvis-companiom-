package com.hadi.jarvis;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
@CapacitorPlugin(name = "JarvisNative")
public class JarvisNativePlugin extends Plugin {
    @PluginMethod public void getPermissionStates(PluginCall call) { call.resolve(new JSObject()); }
    @PluginMethod public void getDeviceStatus(PluginCall call) { call.resolve(new JSObject()); }
    @PluginMethod public void getFocusState(PluginCall call) { call.resolve(new JSObject()); }
    @PluginMethod public void listModels(PluginCall call) { JSObject r=new JSObject(); r.put("models", new com.getcapacitor.JSArray()); call.resolve(r); }
}
