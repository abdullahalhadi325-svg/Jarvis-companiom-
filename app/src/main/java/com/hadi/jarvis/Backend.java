package com.hadi.jarvis;
import android.app.Activity;import android.content.Context;import android.content.Intent;import android.hardware.camera2.CameraManager;import android.net.Uri;import android.os.BatteryManager;import android.widget.*;
import org.json.*;
import java.io.*;import java.net.*;
public final class Backend{
 public interface Cb{void msg(String s);}
 private static final String DEF="https://eoaiibfadxhqkfmggthn.supabase.co/functions/v1/jarvis-api";
 private static volatile boolean polling=false;
 private Backend(){}
 private static String url(Context c){String u=Store.s(c,"backend_url","");return (u==null||u.isEmpty())?DEF:u.replaceAll("/$","");}
 private static String token(Context c){return Store.s(c,"device_token","");}
 public static boolean paired(Context c){String t=token(c);return t!=null&&!t.isEmpty();}
 private static String req(Context c,String method,String path,String body)throws Exception{
  HttpURLConnection x=(HttpURLConnection)new URL(url(c)+path).openConnection();
  x.setRequestMethod(method);x.setConnectTimeout(15000);x.setReadTimeout(20000);
  x.setRequestProperty("Authorization","Bearer "+token(c));x.setRequestProperty("Content-Type","application/json");
  if(body!=null){x.setDoOutput(true);OutputStream o=x.getOutputStream();o.write(body.getBytes("UTF-8"));o.close();}
  int code=x.getResponseCode();InputStream in=code>=400?x.getErrorStream():x.getInputStream();
  if(in==null)throw new Exception("HTTP "+code);
  BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"));StringBuilder sb=new StringBuilder();String l;
  while((l=r.readLine())!=null)sb.append(l);r.close();
  if(code>=400)throw new Exception("HTTP "+code+" "+sb.toString());
  return sb.toString();}
 public static void screen(final Activity a,LinearLayout box){
  try{
   LinearLayout card=Ui.card(a);card.addView(Ui.text(a,"Muse pairing",18,true));
   card.addView(Ui.mutedText(a,paired(a)?"Token save ache — Test koro":"Pair kora nai — device token paste koro",13));
   final EditText u=Ui.input(a,"Backend URL");u.setText(url(a));card.addView(u);
   final EditText t=Ui.input(a,"Device token paste koro");t.setInputType(145);t.setSingleLine(false);t.setLongClickable(true);t.setTextIsSelectable(true);t.setText(token(a));card.addView(t);
   final TextView st=Ui.mutedText(a,"",13);card.addView(st);
   card.addView(Ui.button(a,"Save + Test connection",v->{
    Store.put(a,"backend_url",u.getText().toString().trim());Store.put(a,"device_token",t.getText().toString().trim());
    st.setText("Test hocche…");heartbeat(a,msg->a.runOnUiThread(()->st.setText(msg)));}));
   card.addView(Ui.ghostButton(a,"Pending command check",v->pollOnce(a,msg->a.runOnUiThread(()->st.setText(msg)))));
   box.addView(card);
  }catch(Throwable e){box.addView(Ui.mutedText(a,"Pairing error: "+e.getMessage(),14));}}
 private static void heartbeat(Activity a,Cb cb){
  new Thread(()->{try{
   BatteryManager bm=(BatteryManager)a.getSystemService(Context.BATTERY_SERVICE);
   int batt=bm!=null?bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY):-1;
   JSONObject b=new JSONObject();b.put("battery",batt);b.put("app_version","23.0");b.put("network","android");
   req(a,"POST","/device/heartbeat",b.toString());cb.msg("Connected  Muse pairing kaj korche");
  }catch(Throwable e){cb.msg("Connect holo na: "+e.getMessage());}}).start();}
 public static void poll(Activity a,Cb cb){
  if(polling||!paired(a))return;polling=true;
  new Thread(()->{while(polling){try{pollOnceSync(a,cb);Thread.sleep(30000);}catch(Throwable e){try{Thread.sleep(30000);}catch(Throwable ignored){}}}}).start();}
 public static void pollOnce(Activity a,Cb cb){new Thread(()->{try{pollOnceSync(a,cb);}catch(Throwable e){cb.msg("Check error: "+e.getMessage());}}).start();}
 private static void pollOnceSync(Activity a,Cb cb)throws Exception{
  if(!paired(a)){cb.msg("Pair kora nai");return;}
  String s=req(a,"GET","/device/commands/pending",null);
  JSONArray arr;try{arr=new JSONArray(s);}catch(Throwable e){JSONObject o=new JSONObject(s);arr=o.optJSONArray("commands");if(arr==null)arr=new JSONArray();}
  if(arr.length()==0){cb.msg("Pending command nei");return;}
  for(int i=0;i<arr.length();i++){JSONObject cmd=arr.getJSONObject(i);String id=cmd.optString("id");String type=cmd.optString("type");
   JSONObject params=cmd.optJSONObject("params");if(params==null)params=new JSONObject();
   boolean ok=true;String result="";
   try{
    if("speak".equals(type)){Reflex.speak(a,params.optString("text"));result=params.optString("text");}
    else if("open_app".equals(type)){String pkg=params.optString("package");Intent in=a.getPackageManager().getLaunchIntentForPackage(pkg);
     if(in!=null){in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);a.startActivity(in);}else ok=false;}
    else if("torch".equals(type)){CameraManager cm=(CameraManager)a.getSystemService(Context.CAMERA_SERVICE);
     String cam=cm.getCameraIdList()[0];cm.setTorchMode(cam,params.optBoolean("on",true));}
    else if("get_battery".equals(type)||"get_storage".equals(type)||"status".equals(type)){result=DeviceInfo.summary(a);}
    else if("open_camera".equals(type)){Intent in=new Intent("android.media.action.IMAGE_CAPTURE");in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);a.startActivity(in);}
    else ok=false;
   }catch(Throwable e){ok=false;result=e.getMessage();}
   JSONObject body=new JSONObject();body.put("status",ok?"done":"failed");body.put("result",result);
   try{req(a,"POST","/device/commands/"+id+"/result",body.toString());}catch(Throwable ignored){}
   cb.msg("Muse command: "+type+(ok?" ":" "));}}
 public static void escalate(Activity a,String text,Reflex.Cb cb){
  if(!paired(a)){cb.reply("Boss, Muse pairing kora nai. Settings → Muse pairing-e token paste koro, tahole boro proshner answer ashbe.");return;}
  new Thread(()->{try{
   JSONObject b=new JSONObject();b.put("text",text);b.put("context","jarvis-native");
   String s=req(a,"POST","/device/escalations",b.toString());JSONObject o=new JSONObject(s);String id=o.optString("id");
   a.runOnUiThread(()->cb.reply("Achha boss, Muse-ke pathiyechi — answer ele bolchi…"));
   for(int i=0;i<36;i++){Thread.sleep(5000);String r=req(a,"GET","/device/escalations/"+id,null);JSONObject ro=new JSONObject(r);
    String ans=ro.optString("answer_text");if(ans!=null&&!ans.isEmpty()&&!"null".equals(ans)){String f=ans;a.runOnUiThread(()->cb.reply(f));return;}}
   a.runOnUiThread(()->cb.reply("Muse ekhono answer dey nai boss, ektu pore abar bolo."));
  }catch(Throwable e){a.runOnUiThread(()->cb.reply("Muse connect holo na: "+e.getMessage()));}}).start();}
}
