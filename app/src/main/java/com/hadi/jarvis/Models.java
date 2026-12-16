package com.hadi.jarvis;
import android.app.Activity;import android.app.ActivityManager;import android.content.Context;import android.content.Intent;import android.database.Cursor;import android.net.Uri;import android.provider.OpenableColumns;import android.view.View;import android.widget.*;
import java.io.*;import java.net.*;import java.security.MessageDigest;import java.util.Arrays;import java.util.Comparator;import java.util.Locale;

/**
 * Model centre: bundled STT/TTS/SLM cards (role chip, size, Ready /
 * Not downloaded status chip, Download / Re-download, Use/Select,
 * Upload/import, Delete when ready), Hugging Face + custom-URL download
 * with labelled editable fields, and every downloaded/imported file as
 * its own row card with Use + Delete. Selection is saved as
 * Store "model_<role>" (absolute path of the main file) plus
 * "model_<role>_id". Nothing is hardcoded beyond the bundled defaults:
 * repo/file/revision/role/URL/threads/context are all editable fields.
 * Every action is a real Ui.button / Ui.ghostButton (solid/outline bg).
 */
public final class Models{
 private static final int REQ_IMPORT=9911;
 private static String pendingRole="slm";private static TextView statusRef;private static ProgressBar progressRef;private static LinearLayout boxRef;
 public interface ProgressCb{void onProgress(long got,long total);}
 public static void notifyStatus(String msg,int pct){try{TextView t=statusRef;ProgressBar pb=progressRef;if(t!=null)t.post(()->{t.setText(msg);if(pb!=null&&pct>=0){pb.setVisibility(View.VISIBLE);pb.setProgress(Math.max(0,Math.min(100,pct)));}});}catch(Throwable ignored){}}
 public static final String[][] MODELS={{"stt-bn-zipformer","stt","Zipformer Bangla STT (streaming)","90"},
{"stt-en-small","stt","English small STT","69"},
{"slm-qwen25-05b","slm","Qwen2.5-0.5B-Instruct (quantized)","491"},
{"tts-bn-mms","tts","MMS Bangla TTS (VITS)","114"}};
 public static final String[][][] FILES={{{"encoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/encoder.onnx","90994145","779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516"},{"decoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/decoder.onnx","2093080","fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4"},{"joiner.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/joiner.onnx","1026462","1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6"},{"tokens.txt","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/tokens.txt","6252","6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1"},{"bpe.model","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/bpe.model","8485","c0581bb51956c647018fc6c0d6b625e203ca7b6460ea054d76582dc8aee0c8ad"}},
{{"encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","71082637","0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187"},{"decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","1307236","98da299f471e38bb4e1a8df579b8cc9122d6039576a77e357b3c60f17dd83b02"},{"joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","259335","d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"},{"tokens.txt","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/tokens.txt","5048","49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"},{"bpe.model","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/bpe.model","244865","c53433de083c4a6ad12d034550ef22de68cec62c4f58932a7b6b8b2f1e743fa5"}},
{{"qwen2.5-0.5b-instruct-q4_k_m.gguf","https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf","491400032","74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"}},
{{"model.onnx","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/model.onnx","114417798","e59dbbb2c32aee0c1cdbf3bc4113e89761552c775090f8747fa1d11d7514b507"},{"tokens.txt","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/tokens.txt","554","dccea18a779700cf02507b18ae5a7c77f382a25802ed671bd9c28fa82635a031"},{"config.json","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/config.json","148","4b4d92ed839bbc1d810b5228b34f317a340e7a4fbfa504957ea9b14c53dd9d2e"}}};
 private Models(){}
 public static File dir(Context c){File d=new File(c.getFilesDir(),"models");if(!d.exists())d.mkdirs();return d;}
 public static long ramGb(Context c){try{ActivityManager am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();am.getMemoryInfo(mi);return Math.max(1,Math.round(mi.totalMem/1073741824.0));}catch(Throwable t){return 8;}}
 public static String tier(Context c){long r=ramGb(c);if(r<=4)return "4GB tier: SLM 0.5B Q4, threads 2, context 1024";if(r<=8)return "8GB tier (P30): SLM 0.5B-1.5B Q4, threads 4, context 2048";return "12GB+ tier: SLM/LLM 3B Q4 porjonto, threads 6, context 4096";}
 private static void applyTier(Activity a){long r=ramGb(a);Store.putI(a,"model_threads",r<=4?2:r<=8?4:6);Store.putI(a,"model_context",r<=4?1024:r<=8?2048:4096);Store.put(a,"model_tier",tier(a));}
 private static boolean ready(Context c,int i){for(String[] f:FILES[i]){File x=new File(dir(c),MODELS[i][0]+"__"+f[0]);if(!x.exists()||x.length()!=Long.parseLong(f[2]))return false;}return true;}
 private static File mainFile(Context c,int i){return new File(dir(c),MODELS[i][0]+"__"+FILES[i][0][0]);}
 private static boolean isSelected(Context c,int i){String s=Store.s(c,"model_"+MODELS[i][1],"");return s!=null&&s.equals(mainFile(c,i).getAbsolutePath());}
 private static String fmt(long bytes){if(bytes<1024)return bytes+" B";if(bytes<1048576)return String.format(Locale.US,"%.1f KB",bytes/1024.0);if(bytes<1073741824L)return String.format(Locale.US,"%.1f MB",bytes/1048576.0);return String.format(Locale.US,"%.2f GB",bytes/1073741824.0);}
 private static String normRole(String r){if(r==null)return "slm";r=r.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]","");return r.isEmpty()?"slm":r;}
 private static String roleLabel(String role){if("stt".equals(role))return "STT • শোনা";if("tts".equals(role))return "TTS • বলা";if("slm".equals(role))return "SLM • ছোট মস্তিষ্ক";if("llm".equals(role))return "LLM • বড় মস্তিষ্ক";return role.toUpperCase(Locale.US);}
 private static String inferRole(Activity a,String name){int ix=name.indexOf("__");String pre=ix>0?name.substring(0,ix):"";
  if("stt".equals(pre)||"tts".equals(pre)||"slm".equals(pre)||"llm".equals(pre))return pre;
  for(String[] m:MODELS)if(m[0].equals(pre))return m[1];
  return normRole(Store.s(a,"hf_role","slm"));}
 private static void setStatus(Activity a,String msg){Store.put(a,"download_status",msg);if(statusRef!=null)statusRef.setText(msg);}
 private static void refresh(Activity a){if(boxRef!=null&&boxRef.getParent()!=null)screen(a,boxRef);}
 private static TextView fieldLabel(Activity a,String s){TextView t=Ui.text(a,s,13.5f,true);t.setTextColor(Ui.muted(a));return t;}
 private static LinearLayout labelRow(Activity a,String label,TextView value){LinearLayout r=Ui.row(a);TextView l=Ui.text(a,label,14.5f,true);l.setLayoutParams(Ui.weight(1f));r.addView(l);value.setLayoutParams(Ui.wrapWrap());r.addView(value);return r;}
 private static LinearLayout twoButtons(Activity a,Button left,Button right){LinearLayout r=Ui.row(a);
  LinearLayout.LayoutParams lp=Ui.weight(1f);lp.setMargins(0,Ui.dp(a,4),Ui.dp(a,8),Ui.dp(a,4));left.setLayoutParams(lp);
  LinearLayout.LayoutParams rp=Ui.weight(1f);rp.setMargins(0,Ui.dp(a,4),0,Ui.dp(a,4));right.setLayoutParams(rp);
  r.addView(left);r.addView(right);return r;}
 private static void select(Activity a,String role,File f,String id){Store.put(a,"model_"+role,f.getAbsolutePath());Store.put(a,"model_"+role+"_id",id);
  setStatus(a,"✓ Selected: "+id+" ("+roleLabel(role)+") — এখন থেকে এইটাই ব্যবহৃত হবে");refresh(a);}

 public static void screen(final Activity a,LinearLayout box){
  boxRef=box;box.removeAllViews();box.setOrientation(LinearLayout.VERTICAL);
  try{
   // ---- Header + engine config (sliders show live values) ----
   LinearLayout head=Ui.card(a);head.addView(Ui.text(a,"মডেল ডাউনলোড ও সেটআপ",20,true));
   head.addView(Ui.mutedText(a,"RAM: "+ramGb(a)+"GB • "+tier(a),14));
   head.addView(Ui.mutedText(a,"Android STT/TTS এখন active। Download করা sherpa-onnx / llama.cpp মডেলের engine hook ready — native engine library যোগ হলে offline মডেল চলবে। প্রতিটা কার্ডে Use/Select চাপলে সেই মডেলটাই ওই role-এ বসবে।",13));
   final TextView st=Ui.mutedText(a,Store.s(a,"download_status",""),13);statusRef=st;head.addView(st);
   final ProgressBar pb=Ui.progress(a,Store.i(a,"download_pct",0));progressRef=pb;head.addView(pb);
   head.addView(Ui.button(a,"Smart config apply করো (RAM অনুযায়ী)",v->{applyTier(a);setStatus(a,"Config: threads "+Store.i(a,"model_threads",4)+", context "+Store.i(a,"model_context",2048));refresh(a);}));
   final TextView thVal=Ui.text(a,"",14.5f,true);
   head.addView(labelRow(a,"Threads",thVal));
   final SeekBar th=new SeekBar(a);th.setMax(8);th.setProgress(Math.max(1,Math.min(8,Store.i(a,"model_threads",4))));
   thVal.setText(String.valueOf(th.getProgress()));head.addView(th);
   final TextView cxVal=Ui.text(a,"",14.5f,true);
   head.addView(labelRow(a,"Context size",cxVal));
   final SeekBar cx=new SeekBar(a);cx.setMax(32);cx.setProgress(Math.max(1,Math.min(32,Math.round(Store.i(a,"model_context",2048)/256f))));
   cxVal.setText((cx.getProgress()*256)+" tokens");head.addView(cx);
   th.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
    public void onProgressChanged(SeekBar s,int p,boolean fromUser){if(p<1){s.setProgress(1);p=1;}thVal.setText(String.valueOf(p));}
    public void onStartTrackingTouch(SeekBar s){}
    public void onStopTrackingTouch(SeekBar s){Store.putI(a,"model_threads",Math.max(1,s.getProgress()));setStatus(a,"Threads save হয়েছে: "+Math.max(1,s.getProgress()));}});
   cx.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
    public void onProgressChanged(SeekBar s,int p,boolean fromUser){if(p<1){s.setProgress(1);p=1;}cxVal.setText((p*256)+" tokens");}
    public void onStartTrackingTouch(SeekBar s){}
    public void onStopTrackingTouch(SeekBar s){int val=Math.max(1,s.getProgress())*256;Store.putI(a,"model_context",val);setStatus(a,"Context save হয়েছে: "+val+" tokens");}});
   head.addView(Ui.ghostButton(a,"Threads / context save করো",v->{Store.putI(a,"model_threads",Math.max(1,th.getProgress()));Store.putI(a,"model_context",Math.max(1,cx.getProgress())*256);
    setStatus(a,"Save হয়েছে — threads "+Store.i(a,"model_threads",4)+", context "+Store.i(a,"model_context",2048)+" tokens");}));
   head.addView(Ui.ghostButton(a,"↻ Refresh — অবস্থা আবার দেখো",v->refresh(a)));
   box.addView(head);

   // ---- Bundled model cards ----
   box.addView(Ui.section(a,"তৈরি মডেল — DOWNLOAD / SELECT"));
   for(int i=0;i<MODELS.length;i++){final int idx=i;final String role=MODELS[i][1];
    final boolean isReady=ready(a,i);final boolean selected=isSelected(a,i);
    LinearLayout card=Ui.card(a);
    LinearLayout top=Ui.row(a);TextView title=Ui.text(a,MODELS[i][2],17,true);title.setLayoutParams(Ui.weight(1f));top.addView(title);
    top.addView(Ui.chip(a,roleLabel(role),true));card.addView(top);
    card.addView(Ui.mutedText(a,"সাইজ ~"+MODELS[i][3]+" MB • "+FILES[i].length+"টি ফাইল",13));
    LinearLayout chips=Ui.row(a);
    chips.addView(Ui.chip(a,isReady?"✓ Ready":"Not downloaded",isReady));
    if(selected){TextView sel=Ui.chip(a,"✓ Selected — ব্যবহৃত হচ্ছে",true);
     LinearLayout.LayoutParams slp=Ui.wrapWrap();slp.setMargins(Ui.dp(a,8),0,0,0);sel.setLayoutParams(slp);chips.addView(sel);}
    card.addView(chips);
    String cur=Store.s(a,"model_"+role,"");
    if(!selected&&cur!=null&&!cur.isEmpty())card.addView(Ui.mutedText(a,"এই role-এ এখন selected: "+new File(cur).getName(),12.5f));
    card.addView(Ui.button(a,isReady?"↻ Re-download করো (~"+MODELS[i][3]+" MB)":"⬇ Download করো (~"+MODELS[i][3]+" MB)",v->{
     pb.setVisibility(View.VISIBLE);pb.setProgress(0);progressRef=pb;
     setStatus(a,"Background-এ download শুরু — app বন্ধ করলেও চলবে, .part থেকে resume হবে");JarvisService.downloadModel(a,idx);}));
    if(selected)card.addView(Ui.ghostButton(a,"✓ Selected — এইটাই ব্যবহৃত হচ্ছে",v->select(a,role,mainFile(a,idx),MODELS[idx][0])));
    else if(isReady)card.addView(Ui.button(a,"Use / Select এই মডেল ("+role.toUpperCase(Locale.US)+")",v->select(a,role,mainFile(a,idx),MODELS[idx][0])));
    else card.addView(Ui.ghostButton(a,"Use / Select (আগে Download করো)",v->{setStatus(a,"আগে Download করো — Ready হলে Use/Select করা যাবে");Toast.makeText(a,"আগে Download করো",Toast.LENGTH_SHORT).show();}));
    card.addView(Ui.ghostButton(a,"⬆ Upload / Import এই role-এর জন্য ("+role.toUpperCase(Locale.US)+")",v->importFile(a,role)));
    if(isReady)card.addView(Ui.ghostButton(a,"🗑 Delete ডাউনলোড করা ফাইল",v->{
     for(String[] f:FILES[idx]){new File(dir(a),MODELS[idx][0]+"__"+f[0]).delete();new File(dir(a),MODELS[idx][0]+"__"+f[0]+".part").delete();}
     if(isSelected(a,idx)){Store.put(a,"model_"+role,"");Store.put(a,"model_"+role+"_id","");}
     setStatus(a,"Delete হয়েছে: "+MODELS[idx][2]);refresh(a);}));
    box.addView(card);}

   // ---- Hugging Face (labelled, editable) ----
   box.addView(Ui.section(a,"নিজের মডেল — HUGGING FACE / CUSTOM"));
   LinearLayout hf=Ui.card(a);hf.addView(Ui.text(a,"Hugging Face থেকে নিজের মডেল",17,true));
   hf.addView(Ui.mutedText(a,"সব ঘর editable। Download শেষ হলে নিচের ফাইল তালিকা থেকে Use চাপলেই ওই role-এ বসবে।",13));
   hf.addView(fieldLabel(a,"HF repo (user/model)"));
   final EditText repo=Ui.input(a,"যেমন: Qwen/Qwen2.5-0.5B-Instruct-GGUF");repo.setText(Store.s(a,"hf_repo",""));hf.addView(repo);
   hf.addView(fieldLabel(a,"File name (repo-র ভেতরের পথসহ হতে পারে)"));
   final EditText file=Ui.input(a,"যেমন: model.gguf / model.onnx");file.setText(Store.s(a,"hf_file",""));hf.addView(file);
   hf.addView(fieldLabel(a,"Revision (main / commit hash)"));
   final EditText rev=Ui.input(a,"main");rev.setText(Store.s(a,"hf_rev","main"));hf.addView(rev);
   hf.addView(fieldLabel(a,"Role — কোন কাজে বসবে (stt / tts / slm / llm)"));
   final EditText hfRole=Ui.input(a,"slm");hfRole.setText(Store.s(a,"hf_role","slm"));hf.addView(hfRole);
   hf.addView(Ui.button(a,"⬇ HF থেকে download করো",v->{
     String r=repo.getText().toString().trim(),f=file.getText().toString().trim(),rv=rev.getText().toString().trim();
     String role=normRole(hfRole.getText().toString());
     if(r.isEmpty()||f.isEmpty()){setStatus(a,"HF repo + file name দাও");return;}
     Store.put(a,"hf_repo",r);Store.put(a,"hf_file",f);Store.put(a,"hf_rev",rv.isEmpty()?"main":rv);Store.put(a,"hf_role",role);
     String url="https://huggingface.co/"+r+"/resolve/"+(rv.isEmpty()?"main":rv)+"/"+f.replace(" ","%20");
     pb.setVisibility(View.VISIBLE);pb.setProgress(0);progressRef=pb;
     setStatus(a,"HF download শুরু: "+new File(f).getName()+" ("+roleLabel(role)+")");
     JarvisService.downloadUrl(a,url,role+"__"+new File(f).getName());}));
   hf.addView(Ui.ghostButton(a,"⬆ Upload / Import ফাইল (ফোন থেকে, এই role-এ)",v->{
     String role=normRole(hfRole.getText().toString());Store.put(a,"hf_role",role);importFile(a,role);}));
   box.addView(hf);

   // ---- Custom direct URL (labelled, editable) ----
   LinearLayout cu=Ui.card(a);cu.addView(Ui.text(a,"Custom direct URL থেকে মডেল",17,true));
   cu.addView(fieldLabel(a,"Direct download URL (https://…)"));
   final EditText custom=Ui.input(a,"https://…/model.gguf");custom.setText(Store.s(a,"custom_url",""));cu.addView(custom);
   cu.addView(fieldLabel(a,"Role — কোন কাজে বসবে (stt / tts / slm / llm)"));
   final EditText cuRole=Ui.input(a,"slm");cuRole.setText(Store.s(a,"custom_role","slm"));cu.addView(cuRole);
   cu.addView(Ui.button(a,"⬇ URL থেকে download করো",v->{
     String u=custom.getText().toString().trim();String role=normRole(cuRole.getText().toString());
     if(u.isEmpty()||!(u.startsWith("http://")||u.startsWith("https://"))){setStatus(a,"ঠিকঠাক http/https URL দাও");return;}
     Store.put(a,"custom_url",u);Store.put(a,"custom_role",role);
     String path=Uri.parse(u).getPath();String name=path==null?"":new File(path).getName();
     if(name==null||name.isEmpty())name="custom-model";
     pb.setVisibility(View.VISIBLE);pb.setProgress(0);progressRef=pb;
     setStatus(a,"URL download শুরু: "+name+" ("+roleLabel(role)+")");
     JarvisService.downloadUrl(a,u,role+"__"+name);}));
   cu.addView(Ui.ghostButton(a,"⬆ Upload / Import ফাইল (ফোন থেকে, এই role-এ)",v->{
     String role=normRole(cuRole.getText().toString());Store.put(a,"custom_role",role);importFile(a,role);}));
   box.addView(cu);

   // ---- Downloaded / imported files: one row card each ----
   box.addView(Ui.section(a,"DOWNLOAD / IMPORT করা ফাইল"));
   File[] fs=dir(a).listFiles();
   if(fs==null||fs.length==0){LinearLayout empty=Ui.card(a);
    empty.addView(Ui.mutedText(a,"কোনো ফাইল নেই — উপরে থেকে Download বা Upload/Import করো।",13.5f));
    empty.addView(Ui.ghostButton(a,"⬆ Upload / Import ফাইল (ফোন থেকে)",v->importFile(a,normRole(Store.s(a,"hf_role","slm")))));
    box.addView(empty);}
   else{Arrays.sort(fs,new Comparator<File>(){public int compare(File x,File y){return x.getName().compareToIgnoreCase(y.getName());}});
    long total=0;for(File f:fs)if(f.isFile())total+=f.length();
    LinearLayout sum=Ui.card(a);sum.addView(Ui.mutedText(a,fs.length+"টি ফাইল • মোট "+fmt(total)+" • Use চাপলে ফাইলটা তার role-এ selected হবে, Delete চাপলে মুছে যাবে।",13));box.addView(sum);
    for(File f:fs){if(!f.isFile())continue;final File fileRef=f;final String role=inferRole(a,f.getName());
     final boolean part=f.getName().endsWith(".part");
     final boolean selected=f.getAbsolutePath().equals(Store.s(a,"model_"+role,""));
     LinearLayout rowCard=Ui.card(a);
     LinearLayout top=Ui.row(a);TextView nm=Ui.text(a,f.getName(),14.5f,true);nm.setLayoutParams(Ui.weight(1f));top.addView(nm);
     top.addView(Ui.chip(a,roleLabel(role),true));rowCard.addView(top);
     LinearLayout chips=Ui.row(a);chips.addView(Ui.chip(a,fmt(f.length()),false));
     if(part){TextView pc=Ui.chip(a,"আংশিক (.part)",false);LinearLayout.LayoutParams plp=Ui.wrapWrap();plp.setMargins(Ui.dp(a,8),0,0,0);pc.setLayoutParams(plp);chips.addView(pc);}
     if(selected){TextView sc=Ui.chip(a,"✓ Selected",true);LinearLayout.LayoutParams slp=Ui.wrapWrap();slp.setMargins(Ui.dp(a,8),0,0,0);sc.setLayoutParams(slp);chips.addView(sc);}
     rowCard.addView(chips);
     Button useBtn=selected?Ui.ghostButton(a,"✓ Selected",v->select(a,role,fileRef,fileRef.getName()))
       :Ui.button(a,"Use / Select",v->{if(part){setStatus(a,"এটা আংশিক (.part) ফাইল — download শেষ হলে Use করা যাবে");return;}select(a,role,fileRef,fileRef.getName());});
     Button delBtn=Ui.ghostButton(a,"🗑 Delete",v->{
       if(fileRef.getAbsolutePath().equals(Store.s(a,"model_"+role,""))){Store.put(a,"model_"+role,"");Store.put(a,"model_"+role+"_id","");}
       fileRef.delete();new File(fileRef.getAbsolutePath()+".part").delete();
       setStatus(a,"Delete হয়েছে: "+fileRef.getName());refresh(a);});
     rowCard.addView(twoButtons(a,useBtn,delBtn));
     box.addView(rowCard);}}
  }catch(Throwable t){LinearLayout err=Ui.card(a);err.addView(Ui.mutedText(a,"Models page error: "+t.getMessage(),14));
   err.addView(Ui.button(a,"↻ আবার চেষ্টা করো",v->refresh(a)));box.addView(err);}
 }
 private static void importFile(Activity a,String role){pendingRole=normRole(role);
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");
  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);try{a.startActivityForResult(i,REQ_IMPORT);}catch(Throwable t){setStatus(a,"File picker খোলা গেল না");}}
 public static boolean handleResult(Activity a,int req,int res,Intent data){
  if(req!=REQ_IMPORT)return false;if(res!=Activity.RESULT_OK||data==null||data.getData()==null)return true;
  final Uri uri=data.getData();final String role=pendingRole;new Thread(()->{try{
   String name="imported-model";Cursor cur=a.getContentResolver().query(uri,null,null,null,null);
   if(cur!=null){if(cur.moveToFirst()){int ix=cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(ix>=0&&cur.getString(ix)!=null)name=cur.getString(ix);}cur.close();}
   name=name.replaceAll("[/\\\\]","_");
   File out=new File(dir(a),role+"__"+name);
   InputStream in=a.getContentResolver().openInputStream(uri);if(in==null)throw new Exception("ফাইল পড়া গেল না");
   OutputStream os=new FileOutputStream(out);
   byte[] buf=new byte[65536];int n;while((n=in.read(buf))>0)os.write(buf,0,n);in.close();os.close();
   Store.put(a,"model_"+role,out.getAbsolutePath());Store.put(a,"model_"+role+"_id",out.getName());
   Store.put(a,"download_status","✓ Import + Selected: "+out.getName()+" ("+roleLabel(role)+")");
   a.runOnUiThread(()->{Toast.makeText(a,"Model import হয়েছে — selected",Toast.LENGTH_LONG).show();refresh(a);});
  }catch(Throwable t){a.runOnUiThread(()->setStatus(a,"Import error: "+t.getMessage()));}}).start();return true;}
 public static long fetchResume(Context c,String url,File out,String sha,ProgressCb cb)throws Exception{
  File part=new File(out.getAbsolutePath()+".part");
  long have=part.exists()?part.length():0;
  HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
  conn.setConnectTimeout(30000);conn.setReadTimeout(60000);conn.setInstanceFollowRedirects(true);
  if(have>0)conn.setRequestProperty("Range","bytes="+have+"-");
  int code=conn.getResponseCode();
  boolean append=(code==206&&have>0);
  if(!append)have=0;
  if(code>=400)throw new Exception("HTTP "+code);
  long len=conn.getContentLengthLong();long total=len>0?have+len:0;
  InputStream in=conn.getInputStream();
  OutputStream os=new FileOutputStream(part,append);
  byte[] buf=new byte[65536];int n;long got=have;long lastReport=0;
  while((n=in.read(buf))>0){os.write(buf,0,n);got+=n;
   if(cb!=null&&got-lastReport>524288){lastReport=got;cb.onProgress(got,total);}}
  in.close();os.close();
  if(cb!=null)cb.onProgress(got,total);
  if(sha!=null&&!sha.isEmpty()){
   MessageDigest md=MessageDigest.getInstance("SHA-256");
   InputStream fin=new FileInputStream(part);byte[] b2=new byte[65536];int m;
   while((m=fin.read(b2))>0)md.update(b2,0,m);fin.close();
   StringBuilder sb=new StringBuilder();for(byte b:md.digest())sb.append(String.format("%02x",b));
   if(!sb.toString().equalsIgnoreCase(sha)){part.delete();throw new Exception("SHA mismatch, file delete kora hoyeche");}}
  if(out.exists())out.delete();
  if(!part.renameTo(out))throw new Exception("File save holo na");
  return got;}
}
