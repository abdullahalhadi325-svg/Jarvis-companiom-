package com.hadi.jarvis;
import android.app.Activity;import android.content.Context;import android.content.Intent;import android.hardware.camera2.CameraManager;import android.os.BatteryManager;import android.text.InputType;import android.widget.*;
import org.json.*;
import java.io.*;import java.net.*;

/**
 * Muse pairing (backend): clear English card with labelled, editable
 * Backend URL + device token fields, a status chip, Save + Test and
 * Pending-command buttons (all real Ui.button / Ui.ghostButton with bg).
 * The URL below is only a default — whatever Hadi types in the field is
 * saved to Store and used; clearing it falls back to the default.
 */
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
 private static TextView fieldLabel(Activity a,String s){TextView t=Ui.text(a,s,13.5f,true);t.setTextColor(Ui.muted(a));return t;}
 private static void setStatus(Activity a,TextView st,String msg){Store.put(a,"backend_status",msg);if(st!=null)st.setText(msg);}
 private static void updateChip(Activity a,TextView chip){
  boolean on=paired(a);chip.setText(on?"✓ Token saved":"No token yet");
  chip.setTextColor(on?Ui.colors(a).onAccent:Ui.muted(a));
  chip.setBackground(Ui.solid(a,on?Ui.colors(a).accent:Ui.colors(a).inputFill,999));}
 public static void screen(final Activity a,final LinearLayout box){
  box.removeAllViews();box.setOrientation(LinearLayout.VERTICAL);
  try{
   LinearLayout card=Ui.card(a);
   LinearLayout top=Ui.row(a);TextView title=Ui.text(a,"Muse pairing",17,true);title.setLayoutParams(Ui.weight(1f));top.addView(title);
   final TextView chip=Ui.chip(a,"",paired(a));updateChip(a,chip);top.addView(chip);card.addView(top);
   card.addView(Ui.mutedText(a,"Connect Jarvis to Muse — then big questions, pending commands and sync will work.",13.5f));
   card.addView(Ui.mutedText(a,"1) Paste the device token below  2) Tap Save + Test  3) When it says \"Connected\", pairing is done.",13.5f));
   card.addView(fieldLabel(a,"Backend URL (editable — a default is provided)"));
   final EditText u=Ui.input(a,"Backend URL");u.setSingleLine(true);u.setText(url(a));card.addView(u);
   card.addView(fieldLabel(a,"Device token (paste it — never share it)"));
   final EditText t=Ui.input(a,"Paste device token");
   t.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
   t.setSingleLine(true);t.setLongClickable(true);t.setTextIsSelectable(true);t.setText(token(a));card.addView(t);
   String savedStatus=Store.s(a,"backend_status","");
   if(savedStatus.matches(".*[\u0980-\u09FF].*"))savedStatus="";
   final TextView st=Ui.mutedText(a,savedStatus.isEmpty()?(paired(a)?"Token saved — checking connection…":"Not paired — paste the device token, then tap Save + Test"):savedStatus,13.5f);
   card.addView(st);
   card.addView(Ui.button(a,"Save + Test connection",v->{
    String tok=t.getText().toString().replaceAll("\\s+","");
    String bu=u.getText().toString().trim();
    Store.put(a,"backend_url",bu);Store.put(a,"device_token",tok);
    if(bu.isEmpty())u.setText(url(a));
    updateChip(a,chip);
    if(tok.isEmpty()){setStatus(a,st,"Paste the device token first, then tap Save + Test.");return;}
    setStatus(a,st,"Saved — testing the connection…");
    heartbeat(a,msg->a.runOnUiThread(()->{setStatus(a,st,msg);updateChip(a,chip);
     if(msg.startsWith("✓ Connected"))JarvisService.startSync(a);}));}));
   card.addView(Ui.ghostButton(a,"Check pending commands",v->{
    if(!paired(a)){setStatus(a,st,"Not paired — add a token and tap Save + Test first.");return;}
    setStatus(a,st,"Checking pending commands…");
    pollOnce(a,msg->a.runOnUiThread(()->setStatus(a,st,msg)));}));
   card.addView(Ui.ghostButton(a,"Restore default Backend URL",v->{
    u.setText(DEF);Store.put(a,"backend_url",DEF);setStatus(a,st,"Default URL restored — tap Save + Test to verify.");}));
   card.addView(Ui.ghostButton(a,"Remove token (unpair)",v->{
    Store.put(a,"device_token","");t.setText("");updateChip(a,chip);
    setStatus(a,st,"Token removed — Jarvis is unpaired. Paste a token and tap Save + Test to pair again.");}));
   box.addView(card);
   if(paired(a))heartbeat(a,msg->a.runOnUiThread(()->{setStatus(a,st,msg);updateChip(a,chip);}));
  }catch(Throwable e){LinearLayout err=Ui.card(a);err.addView(Ui.mutedText(a,"Pairing error: "+e.getMessage(),14));
   err.addView(Ui.button(a,"Retry",v->screen(a,box)));box.addView(err);}}
 public static void heartbeatSync(Context a)throws Exception{
   BatteryManager bm=(BatteryManager)a.getSystemService(Context.BATTERY_SERVICE);
   int batt=bm!=null?bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY):-1;
   String ver="";try{ver=a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}catch(Throwable ignored){}
   JSONObject b=new JSONObject();b.put("battery",batt);b.put("app_version",ver==null?"":ver);b.put("network","android");
   req(a,"POST","/device/heartbeat",b.toString());}
 private static void heartbeat(Activity a,Cb cb){
  new Thread(()->{try{heartbeatSync(a);cb.msg("✓ Connected — Muse pairing is working");
  }catch(Throwable e){cb.msg("✗ Couldn't connect: "+e.getMessage()+" — check the URL and token");}}).start();}
 public static void poll(Activity a,Cb cb){
  if(polling||!paired(a))return;polling=true;
  new Thread(()->{while(polling){try{pollOnceSync(a,cb);Thread.sleep(30000);}catch(Throwable e){try{Thread.sleep(30000);}catch(Throwable ignored){}}}}).start();}
 public static void pollOnce(Activity a,Cb cb){new Thread(()->{try{pollOnceSync(a,cb);}catch(Throwable e){cb.msg("Check error: "+e.getMessage());}}).start();}
 public static void pollOnceSync(Context a,Cb cb)throws Exception{
  if(!paired(a)){cb.msg("Not paired — add a token and tap Save + Test first.");return;}
  String s=req(a,"GET","/device/commands/pending",null);
  JSONArray arr;try{arr=new JSONArray(s);}catch(Throwable e){JSONObject o=new JSONObject(s);arr=o.optJSONArray("commands");if(arr==null)arr=new JSONArray();}
  if(arr.length()==0){cb.msg("No pending commands — all good.");return;}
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
   cb.msg("Muse command received: "+type+(ok?" — done ✓":" — failed ✗"));}}
 public static void escalate(Activity a,String text,Reflex.Cb cb){
  if(!paired(a)){cb.reply("Boss, Muse pairing করা নেই। Settings → Muse pairing-এ token paste করো, তাহলে বড় প্রশ্নের answer আসবে।");return;}
  new Thread(()->{try{
   JSONObject b=new JSONObject();b.put("text",text);b.put("context","jarvis-native");
   String s=req(a,"POST","/device/escalations",b.toString());JSONObject o=new JSONObject(s);String id=o.optString("id");
   a.runOnUiThread(()->cb.reply("আচ্ছা boss, Muse-কে পাঠিয়েছি — answer এলে বলছি…"));
   for(int i=0;i<36;i++){Thread.sleep(5000);String r=req(a,"GET","/device/escalations/"+id,null);JSONObject ro=new JSONObject(r);
    String ans=ro.optString("answer_text");if(ans!=null&&!ans.isEmpty()&&!"null".equals(ans)){String f=ans;a.runOnUiThread(()->cb.reply(f));return;}}
   a.runOnUiThread(()->cb.reply("Muse এখনো answer দেয়নি boss, একটু পরে আবার বলো।"));
  }catch(Throwable e){a.runOnUiThread(()->cb.reply("Muse connect হলো না: "+e.getMessage()));}}).start();}
}
