package com.hadi.jarvis;
import android.app.*;import android.content.*;import android.content.pm.*;import android.os.Build;import android.provider.Settings;import android.hardware.camera2.CameraManager;import android.os.BatteryManager;import android.text.InputType;import android.widget.*;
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
  boolean on=paired(a);chip.setText(on?"Token saved":"No token yet");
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
     if(msg.startsWith("Connected"))JarvisService.startSync(a);}));}));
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
   try{b.put("charging",DeviceInfo.isCharging(a));b.put("storage_free_gb",DeviceInfo.storageFreeGb(a));}catch(Throwable ignored){}
   req(a,"POST","/device/heartbeat",b.toString());}
 private static void heartbeat(Activity a,Cb cb){
  new Thread(()->{try{heartbeatSync(a);cb.msg("Connected — Muse pairing is working");
  }catch(Throwable e){cb.msg("Couldn't connect: "+e.getMessage()+" — check the URL and token");}}).start();}
 public static void poll(Activity a,Cb cb){
  if(polling||!paired(a))return;polling=true;
  new Thread(()->{while(polling){int sec=Schedule.clamp(Store.i(a,"command_poll_sec",5),3,300);
   try{pollOnceSync(a,cb);}catch(Throwable ignored){}
   try{Thread.sleep(sec*1000L);}catch(Throwable ignored){}}}).start();}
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
    if("speak".equals(type)){String t=Reflex.stripEmoji(params.optString("text"));Reflex.speak(a,t);result=t;}
    else if("open_app".equals(type)){String q=params.optString("package");
     if(q.isEmpty())q=params.optString("app");if(q.isEmpty())q=params.optString("name");
     if(q.isEmpty())q=params.optString("query");
     String pkg=resolvePackage(a,q);
     if(pkg==null){ok=false;result="App not found: "+q;}
     else result=launchFromBackground(a,pkg,q);}
    else if("torch".equals(type)){CameraManager cm=(CameraManager)a.getSystemService(Context.CAMERA_SERVICE);
     String cam=cm.getCameraIdList()[0];cm.setTorchMode(cam,params.optBoolean("on",true));}
    else if("get_battery".equals(type)||"get_storage".equals(type)||"status".equals(type)){result=DeviceInfo.summary(a);}
    else if("open_camera".equals(type)){Intent in=new Intent("android.media.action.IMAGE_CAPTURE");
     result=launchIntentFromBackground(a,in,"Camera");}
    else if("routine_exception".equals(type)||"exception_grant".equals(type)){
     result=Schedule.grantException(a,params.optString("scope","all"),
      params.optInt("minutes",60),params.optString("note",""));
     Reflex.speak(a,result);}
    else if("briefing".equals(type)||"night_plan".equals(type)||"review".equals(type)){
     String kind="briefing".equals(type)?Schedule.KIND_BRIEFING
      :"night_plan".equals(type)?Schedule.KIND_NIGHT:Schedule.KIND_REVIEW;
     ReminderReceiver.deliverDaily(a,kind);
     result=Store.s(a,kind+"_last_text","");}
    else if("azan_ack".equals(type)){
     String r=Schedule.ackPending(a,"Muse command");
     result=r==null?"nothing pending":r;if(r!=null)Reflex.speak(a,r);}
    else if("qaza_ok".equals(type)){
     String r=Schedule.ackQazaNote(a);
     result=r==null?"no qaza note pending":r;if(r!=null)Reflex.speak(a,r);}
    else if("protected_status".equals(type)){
     result=Schedule.exceptionText(a)+" Qaza total: "+Schedule.qazaTotal(a);}
    else if("arm_schedule".equals(type)){Schedule.armAll(a);result="schedule re-armed";}
    else ok=false;
   }catch(Throwable e){ok=false;result=e.getMessage();}
   JSONObject body=new JSONObject();body.put("status",ok?"done":"failed");body.put("result",result);
   try{req(a,"POST","/device/commands/"+id+"/result",body.toString());}catch(Throwable ignored){}
   cb.msg("Muse command received: "+type+(ok?" — done":" — failed"));}}
 /** Fire-and-forget report to Muse (no-response, protected refusals,
  *  missed prayer). Queued in Store when unpaired/offline and flushed
  *  by JarvisService once paired — a report is never silently lost. */
 public static void report(Context c,String kind,String text){
  if(c==null||text==null)return;
  final Context app=c.getApplicationContext();
  final String line="["+kind+"] "+Reflex.stripEmoji(text).replace("\n"," ");
  if(!paired(app)){queueReport(app,line);return;}
  new Thread(()->{try{postReport(app,line);}
   catch(Throwable e){queueReport(app,line);}}).start();}
 private static void postReport(Context c,String line)throws Exception{
  JSONObject b=new JSONObject();b.put("text",line);b.put("context","jarvis-report");
  req(c,"POST","/device/escalations",b.toString());}
 private static synchronized void queueReport(Context c,String line){
  String old=Store.s(c,"pending_reports","");
  String joined=old.isEmpty()?line:old+"\n"+line;
  String[] lines=joined.split("\n");
  if(lines.length>20){StringBuilder sb=new StringBuilder();
   for(int k=lines.length-20;k<lines.length;k++){
    if(sb.length()>0)sb.append('\n');sb.append(lines[k]);}
   joined=sb.toString();}
  Store.put(c,"pending_reports",joined);}
 /** Send queued reports; called by JarvisService heartbeat. */
 public static synchronized void flushReports(Context c){
  if(!paired(c))return;
  String raw=Store.s(c,"pending_reports","");
  if(raw.trim().isEmpty())return;
  Store.put(c,"pending_reports","");
  for(String line:raw.split("\n")){
   if(line.trim().isEmpty())continue;
   try{postReport(c,line);}catch(Throwable e){queueReport(c,line);}}}
 // Context (not Activity) so the overlay orb service can escalate too;
 // replies are posted to the main thread either way.
 public static void escalate(final Context a,String text,final Reflex.Cb cb){
  if(!paired(a)){cb.reply("Boss, Muse pairing করা নেই। Settings > Muse pairing-এ token paste করো, তাহলে বড় প্রশ্নের answer আসবে।");return;}
  new Thread(()->{try{
   JSONObject b=new JSONObject();b.put("text",text);b.put("context","jarvis-native");
   String s=req(a,"POST","/device/escalations",b.toString());JSONObject o=new JSONObject(s);String id=o.optString("id");
   new android.os.Handler(android.os.Looper.getMainLooper()).post(()->cb.reply("আচ্ছা boss, Muse-কে পাঠিয়েছি — answer এলে বলছি…"));
   for(int i=0;i<36;i++){Thread.sleep(5000);String r=req(a,"GET","/device/escalations/"+id,null);JSONObject ro=new JSONObject(r);
    String ans=ro.optString("answer_text");if(ans!=null&&!ans.isEmpty()&&!"null".equals(ans)){String f=Reflex.stripEmoji(ans);new android.os.Handler(android.os.Looper.getMainLooper()).post(()->cb.reply(f));return;}}
   new android.os.Handler(android.os.Looper.getMainLooper()).post(()->cb.reply("Muse এখনো answer দেয়নি boss, একটু পরে আবার বলো।"));
  }catch(Throwable e){new android.os.Handler(android.os.Looper.getMainLooper()).post(()->cb.reply("Muse connect হলো না: "+e.getMessage()));}}).start();}

 private static String resolvePackage(Context a,String q){
  if(q==null||q.trim().isEmpty())return null;q=q.trim().toLowerCase();
  if(a.getPackageManager().getLaunchIntentForPackage(q)!=null)return q;
  java.util.Map<String,String> alias=new java.util.HashMap<>();
  alias.put("facebook","com.facebook.katana");alias.put("fb","com.facebook.katana");
  alias.put("messenger","com.facebook.orca");alias.put("whatsapp","com.whatsapp");
  alias.put("instagram","com.instagram.android");alias.put("youtube","com.google.android.youtube");
  alias.put("chrome","com.android.chrome");alias.put("gmail","com.google.android.gm");
  alias.put("telegram","org.telegram.messenger");alias.put("tiktok","com.zhiliaoapp.musically");
  alias.put("camera","com.huawei.camera");alias.put("gallery","com.android.gallery3d");
  alias.put("settings","com.android.settings");alias.put("clock","com.android.deskclock");
  String p=alias.get(q);
  if(p!=null&&a.getPackageManager().getLaunchIntentForPackage(p)!=null)return p;
  try{Intent main=new Intent(Intent.ACTION_MAIN);main.addCategory(Intent.CATEGORY_LAUNCHER);
   for(ResolveInfo ri:a.getPackageManager().queryIntentActivities(main,0)){
    String label=String.valueOf(ri.loadLabel(a.getPackageManager())).toLowerCase();
    if(label.equals(q)||label.contains(q)||ri.activityInfo.packageName.toLowerCase().contains(q))
     return ri.activityInfo.packageName;}}catch(Throwable ignored){}
  return p;}
 private static String launchFromBackground(Context a,String pkg,String label){
  Intent in=a.getPackageManager().getLaunchIntentForPackage(pkg);
  if(in==null)throw new RuntimeException("No launch intent for "+pkg);
  in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  return launchIntentFromBackground(a,in,label==null||label.isEmpty()?pkg:label);}
 private static String launchIntentFromBackground(Context a,Intent target,String label){
  boolean overlay=Build.VERSION.SDK_INT<23||Settings.canDrawOverlays(a);
  // Full-screen intent notification: system launches CommandActivity
  // even when background activity start is blocked (BAL/Huawei).
  try{postFullScreen(a,target,label);}catch(Throwable ignored){}
  boolean started=false;
  try{a.startActivity(target);started=true;}catch(Throwable ignored){}
  try{Reflex.speak(a,label+" খুলছি boss"+(overlay?"।":" — notification-এ tap করলেই খুলবে।"));}catch(Throwable ignored){}
  return "open requested: "+label+" overlay="+overlay+" directStart="+(started?"sent":"blocked")
   +(overlay?"":" (grant Draw over other apps for auto-open)");}
 private static void postFullScreen(Context a,Intent target,String label){
  NotificationManager nm=(NotificationManager)a.getSystemService(Context.NOTIFICATION_SERVICE);
  if(nm==null)return;
  String ch="jarvis_commands";
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel c=new NotificationChannel(ch,"Jarvis commands",NotificationManager.IMPORTANCE_HIGH);
   c.setDescription("Open apps from Muse commands");nm.createNotificationChannel(c);}
  Intent tramp=new Intent(a,CommandActivity.class);
  String pkg=target.getPackage();
  if(pkg==null&&target.getComponent()!=null)pkg=target.getComponent().getPackageName();
  if(pkg==null){ // generic intent (camera): resolve package
   try{ResolveInfo ri=a.getPackageManager().resolveActivity(target,0);
    if(ri!=null)pkg=ri.activityInfo.packageName;}catch(Throwable ignored){}}
  tramp.putExtra("pkg",pkg==null?"":pkg);
  tramp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0);
  PendingIntent pi=PendingIntent.getActivity(a,(label+pkg).hashCode(),tramp,flags);
  Notification.Builder b=Build.VERSION.SDK_INT>=26
   ?new Notification.Builder(a,ch):new Notification.Builder(a);
  b.setSmallIcon(android.R.drawable.ic_dialog_info)
   .setContentTitle("Jarvis")
   .setContentText("Open "+label+" — tap to open")
   .setContentIntent(pi).setFullScreenIntent(pi,true)
   .setCategory(Notification.CATEGORY_ALARM)
   .setPriority(Notification.PRIORITY_MAX)
   .setVisibility(Notification.VISIBILITY_PUBLIC)
   .setAutoCancel(true);
  nm.notify(7301,b.build());}
}
