package com.hadi.jarvis;
import android.app.Activity;import android.app.ActivityManager;import android.content.Context;import android.content.Intent;import android.database.Cursor;import android.net.Uri;import android.provider.OpenableColumns;import android.view.View;import android.widget.*;
import java.io.*;import java.net.*;import java.security.MessageDigest;
public final class Models{
 private static final int REQ_IMPORT=9911;
 private static String pendingRole="slm";private static TextView statusRef;
 private static final String[][] MODELS={{"stt-bn-zipformer","stt","Zipformer Bangla STT (streaming)","90"},
{"stt-en-small","stt","English small STT","69"},
{"slm-qwen25-05b","slm","Qwen2.5-0.5B-Instruct (quantized)","491"},
{"tts-bn-mms","tts","MMS Bangla TTS (VITS)","114"}};
 private static final String[][][] FILES={{{"encoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/encoder.onnx","90994145","779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516"},{"decoder.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/decoder.onnx","2093080","fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4"},{"joiner.onnx","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/joiner.onnx","1026462","1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6"},{"tokens.txt","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/tokens.txt","6252","6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1"},{"bpe.model","https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/bpe.model","8485","c0581bb51956c647018fc6c0d6b625e203ca7b6460ea054d76582dc8aee0c8ad"}},
{{"encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","71082637","0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187"},{"decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx","1307236","98da299f471e38bb4e1a8df579b8cc9122d6039576a77e357b3c60f17dd83b02"},{"joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx","259335","d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"},{"tokens.txt","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/tokens.txt","5048","49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"},{"bpe.model","https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/bpe.model","244865","c53433de083c4a6ad12d034550ef22de68cec62c4f58932a7b6b8b2f1e743fa5"}},
{{"qwen2.5-0.5b-instruct-q4_k_m.gguf","https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf","491400032","74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"}},
{{"model.onnx","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/model.onnx","114417798","e59dbbb2c32aee0c1cdbf3bc4113e89761552c775090f8747fa1d11d7514b507"},{"tokens.txt","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/tokens.txt","554","dccea18a779700cf02507b18ae5a7c77f382a25802ed671bd9c28fa82635a031"},{"config.json","https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/config.json","148","4b4d92ed839bbc1d810b5228b34f317a340e7a4fbfa504957ea9b14c53dd9d2e"}}};
 private Models(){}
 public static File dir(Context c){File d=new File(c.getFilesDir(),"models");if(!d.exists())d.mkdirs();return d;}
 public static long ramGb(Context c){try{ActivityManager am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();am.getMemoryInfo(mi);return Math.max(1,Math.round(mi.totalMem/1073741824.0));}catch(Throwable t){return 8;}}
 public static String tier(Context c){long r=ramGb(c);if(r<=4)return "4GB tier: SLM 0.5B Q4, threads 2, context 1024";if(r<=8)return "8GB tier (P30): SLM 0.5B-1.5B Q4, threads 4, context 2048";return "12GB+ tier: SLM/LLM 3B Q4 porjonto, threads 6, context 4096";}
 private static void applyTier(Activity a){long r=ramGb(a);Store.putI(a,"model_threads",r<=4?2:r<=8?4:6);Store.putI(a,"model_context",r<=4?1024:r<=8?2048:4096);Store.put(a,"model_tier",tier(a));}
 private static boolean ready(Context c,int i){for(String[] f:FILES[i]){File x=new File(dir(c),MODELS[i][0]+"__"+f[0]);if(!x.exists()||x.length()!=Long.parseLong(f[2]))return false;}return true;}
 public static void screen(final Activity a,LinearLayout box){
  try{
   LinearLayout head=Ui.card(a);head.addView(Ui.text(a,"মডেল ডাউনলোড ও সেটআপ",20,true));
   head.addView(Ui.mutedText(a,"RAM: "+ramGb(a)+"GB • "+tier(a),14));
   head.addView(Ui.mutedText(a,"Android STT/TTS ekhon active. Download kora sherpa-onnx / llama.cpp model engine hook ready — native engine library jog hole offline model cholbe.",13));
   final TextView st=Ui.mutedText(a,"",13);statusRef=st;head.addView(st);
   head.addView(Ui.button(a,"Smart config apply koro (RAM onujayi)",v->{applyTier(a);st.setText("Config: threads "+Store.i(a,"model_threads",4)+", context "+Store.i(a,"model_context",2048));}));
   // sliders threads/context
   head.addView(Ui.text(a,"Threads",14,true));final SeekBar th=new SeekBar(a);th.setMax(8);th.setProgress(Store.i(a,"model_threads",4));head.addView(th);
   head.addView(Ui.text(a,"Context size",14,true));final SeekBar cx=new SeekBar(a);cx.setMax(8192);cx.setProgress(Store.i(a,"model_context",2048));head.addView(cx);
   head.addView(Ui.ghostButton(a,"Threads/context save",v->{Store.putI(a,"model_threads",Math.max(1,th.getProgress()));Store.putI(a,"model_context",Math.max(256,cx.getProgress()));st.setText("Save hoyeche");}));
   box.addView(head);
   for(int i=0;i<MODELS.length;i++){final int idx=i;LinearLayout card=Ui.card(a);
    card.addView(Ui.text(a,MODELS[i][2],17,true));
    card.addView(Ui.mutedText(a,MODELS[i][1].toUpperCase()+" • ~"+MODELS[i][3]+" MB • "+(ready(a,i)?"Ready ✓ download করা আছে":"Download করা নেই"),13));
    final ProgressBar pb=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);pb.setMax(100);pb.setVisibility(View.GONE);card.addView(pb);
    card.addView(Ui.button(a,ready(a,i)?"Abar download koro":"Download করো (~"+MODELS[i][3]+" MB)",v->download(a,idx,pb,st)));
    card.addView(Ui.ghostButton(a,"Delete",v->{for(String[] f:FILES[idx])new File(dir(a),MODELS[idx][0]+"__"+f[0]).delete();st.setText("Delete hoyeche — page refresh koro");}));
    card.addView(Ui.ghostButton(a,"Ei role-e file upload/import",v->importFile(a,MODELS[idx][1])));
    box.addView(card);}
   // custom HF
   LinearLayout hf=Ui.card(a);hf.addView(Ui.text(a,"Hugging Face theke nijer model",17,true));
   final EditText repo=Ui.input(a,"HF repo (user/model)");repo.setText(Store.s(a,"hf_repo",""));hf.addView(repo);
   final EditText file=Ui.input(a,"File name (model.gguf / model.onnx)");file.setText(Store.s(a,"hf_file",""));hf.addView(file);
   final EditText rev=Ui.input(a,"Revision (main / commit)");rev.setText(Store.s(a,"hf_rev","main"));hf.addView(rev);
   final EditText role=Ui.input(a,"Role: stt / tts / slm / llm");role.setText(Store.s(a,"hf_role","slm"));hf.addView(role);
   final ProgressBar pb2=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);pb2.setMax(100);pb2.setVisibility(View.GONE);hf.addView(pb2);
   hf.addView(Ui.button(a,"HF theke download",v->{
     String r=repo.getText().toString().trim(),f=file.getText().toString().trim(),rv=rev.getText().toString().trim();
     if(r.isEmpty()||f.isEmpty()){st.setText("Repo + file name dao");return;}
     Store.put(a,"hf_repo",r);Store.put(a,"hf_file",f);Store.put(a,"hf_rev",rv);Store.put(a,"hf_role",role.getText().toString().trim());
     String url="https://huggingface.co/"+r+"/resolve/"+(rv.isEmpty()?"main":rv)+"/"+f;
     downloadUrl(a,url,role.getText().toString().trim()+"__"+new File(f).getName(),null,pb2,st);}));
   final EditText custom=Ui.input(a,"Custom direct URL");hf.addView(custom);
   hf.addView(Ui.ghostButton(a,"URL theke download",v->{String u=custom.getText().toString().trim();if(!u.isEmpty())downloadUrl(a,u,"custom__"+new File(Uri.parse(u).getPath()).getName(),null,pb2,st);}));
   hf.addView(Ui.ghostButton(a,"Upload file (phone theke import)",v->importFile(a,role.getText().toString().trim())));
   box.addView(hf);
   // imported list
   LinearLayout imp=Ui.card(a);imp.addView(Ui.text(a,"Download/import kora file",16,true));
   File[] fs=dir(a).listFiles();if(fs==null||fs.length==0)imp.addView(Ui.mutedText(a,"Kono file nei",13));
   else for(File f:fs)imp.addView(Ui.mutedText(a,f.getName()+" • "+(f.length()/1048576)+" MB",12));
   box.addView(imp);
  }catch(Throwable t){box.addView(Ui.mutedText(a,"Models page error: "+t.getMessage(),14));}
 }
 private static void importFile(Activity a,String role){pendingRole=(role==null||role.isEmpty())?"slm":role;
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");
  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);try{a.startActivityForResult(i,REQ_IMPORT);}catch(Throwable t){if(statusRef!=null)statusRef.setText("File picker khola gelo na");}}
 public static boolean handleResult(Activity a,int req,int res,Intent data){
  if(req!=REQ_IMPORT)return false;if(res!=Activity.RESULT_OK||data==null||data.getData()==null)return true;
  final Uri uri=data.getData();new Thread(()->{try{
   String name="imported-model";Cursor cur=a.getContentResolver().query(uri,null,null,null,null);
   if(cur!=null){if(cur.moveToFirst()){int ix=cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(ix>=0&&cur.getString(ix)!=null)name=cur.getString(ix);}cur.close();}
   File out=new File(dir(a),pendingRole+"__"+name);
   InputStream in=a.getContentResolver().openInputStream(uri);OutputStream os=new FileOutputStream(out);
   byte[] buf=new byte[65536];int n;while((n=in.read(buf))>0)os.write(buf,0,n);in.close();os.close();
   Store.put(a,"model_"+pendingRole,out.getAbsolutePath());
   a.runOnUiThread(()->{if(statusRef!=null)statusRef.setText("Import hoyeche: "+out.getName());Toast.makeText(a,"Model import hoyeche",Toast.LENGTH_LONG).show();});
  }catch(Throwable t){a.runOnUiThread(()->{if(statusRef!=null)statusRef.setText("Import error: "+t.getMessage());});}}).start();return true;}
 private static void download(Activity a,int idx,ProgressBar pb,TextView st){
  new Thread(()->{try{long total=0,done=0;for(String[] f:FILES[idx])total+=Long.parseLong(f[2]);
   a.runOnUiThread(()->pb.setVisibility(View.VISIBLE));
   for(String[] f:FILES[idx]){done+=fetch(a,f[1],new File(dir(a),MODELS[idx][0]+"__"+f[0]),f[3],done,total,pb,st);}
   a.runOnUiThread(()->{st.setText(MODELS[idx][2]+" Ready ✓ SHA verify hoyeche");pb.setProgress(100);});
  }catch(Throwable t){a.runOnUiThread(()->st.setText("Download error: "+t.getMessage()));}}).start();}
 private static void downloadUrl(Activity a,String url,String name,String sha,ProgressBar pb,TextView st){
  new Thread(()->{try{a.runOnUiThread(()->pb.setVisibility(View.VISIBLE));fetch(a,url,new File(dir(a),name),sha,0,0,pb,st);
   a.runOnUiThread(()->st.setText("Download hoyeche: "+name));}catch(Throwable t){a.runOnUiThread(()->st.setText("Download error: "+t.getMessage()));}}).start();}
 private static long fetch(Activity a,String url,File out,String sha,long doneBefore,long total,ProgressBar pb,TextView st)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(30000);c.setReadTimeout(60000);c.setInstanceFollowRedirects(true);
  long len=c.getContentLengthLong();File part=new File(out.getAbsolutePath()+".part");
  InputStream in=c.getInputStream();OutputStream os=new FileOutputStream(part);MessageDigest md=MessageDigest.getInstance("SHA-256");
  byte[] buf=new byte[65536];int n;long got=0;
  while((n=in.read(buf))>0){os.write(buf,0,n);md.update(buf,0,n);got+=n;final long g=got;
   a.runOnUiThread(()->{long den=total>0?total:len;if(den>0)pb.setProgress((int)((doneBefore+g)*100/den));st.setText("Downloading… "+((doneBefore+g)/1048576)+" MB");});}
  in.close();os.close();
  if(sha!=null&&!sha.isEmpty()){StringBuilder sb=new StringBuilder();for(byte b:md.digest())sb.append(String.format("%02x",b));
   if(!sb.toString().equalsIgnoreCase(sha)){part.delete();throw new Exception("SHA mismatch, file delete kora hoyeche");}}
  if(out.exists())out.delete();if(!part.renameTo(out))throw new Exception("File save holo na");return got;}
}
