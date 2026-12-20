package app.stark.alfred;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.webkit.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class Main extends Activity {
  WebView web;
  private String pendingReport;
  AgentClient agent = new AgentClient(this);
  ToolGateway gateway = new ToolGateway(this);
  GeminiAiClient gemini;
  AgentMemoryStore memoryStore;
  AgentMacroStore macroStore;
  GoogleSearchScraper searchScraper;
  PipelineOrchestrator pipeline;
  volatile boolean foreground = false;
  private AlertDialog actionDialog;
  @Override protected void onResume(){super.onResume();foreground=true;}
  @Override protected void onPause(){foreground=false; if(recognizer!=null){recognizer.cancel();recognizer.destroy();recognizer=null;}super.onPause();}
  boolean arabic(){
    try{return "ar".equals(new JSONObject(Vault.get(this,"data","{}")).optString("lang"));}
    catch(Exception e){return false;}
  }
  String tr(String en,String ar){return arabic()?ar:en;}
  synchronized void audit(String title,String outcome){
    try{
      JSONArray old=new JSONArray(Vault.get(this,"approval.audit","[]"));JSONArray next=new JSONArray();
      for(int i=Math.max(0,old.length()-99);i<old.length();i++)next.put(old.get(i));
      next.put(new JSONObject().put("time",System.currentTimeMillis()).put("kind",title).put("decision",outcome));
      Vault.set(this,"approval.audit",next.toString());
    }catch(Exception ignored){}
  }
  void approve(String title,String detail,Runnable action,Runnable denied){
    runOnUiThread(()->{
      if(!foreground||isFinishing()||isDestroyed()||actionDialog!=null){audit(title,"unavailable");denied.run();return;}
      actionDialog=new AlertDialog.Builder(this).setTitle(title).setMessage(detail)
        .setNegativeButton(tr("Deny","رفض"),(d,w)->{audit(title,"denied");denied.run();})
        .setPositiveButton(tr("Approve","موافقة"),(d,w)->{if(foreground&&!isFinishing()){audit(title,"approved");action.run();}else{audit(title,"unavailable");denied.run();}})
        .setOnCancelListener(d->{audit(title,"cancelled");denied.run();}).create();
      actionDialog.setOnDismissListener(d->actionDialog=null);
      actionDialog.show();
    });
  }
  ExecutorService jobs = Executors.newFixedThreadPool(3);
  TextToSpeech speaker;
  SpeechRecognizer recognizer;
  boolean ready;
  volatile String photo = "", shared = "";
  static final String[] URLS = {
    "https://api.openai.com/v1/chat/completions",
    "https://api.deepseek.com/chat/completions",
    "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
  };

  static String read(InputStream stream) throws IOException {
    try (InputStream in = stream;
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buf = new byte[8192];
      int count;
      while ((count = in.read(buf)) != -1) {
        out.write(buf, 0, count);
        if (out.size() > 3000000) throw new IOException();
      }
      return out.toString("UTF-8");
    }
  }

  public void onCreate(Bundle b) {
    super.onCreate(b);
    AppCheckHelper.configureAppCheck(this, getIntent());
    gemini = new GeminiAiClient(this);
    memoryStore = new AgentMemoryStore(this);
    macroStore = new AgentMacroStore(this);
    searchScraper = new GoogleSearchScraper(this);
    pipeline = new PipelineOrchestrator(this, gemini, memoryStore);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (Intent.ACTION_SEND.equals(getIntent().getAction()))
      shared = getIntent().getStringExtra(Intent.EXTRA_TEXT);
    web = new WebView(this);
    android.widget.FrameLayout root = new android.widget.FrameLayout(this);
    setContentView(root);
    root.addView(web);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          if (Build.VERSION.SDK_INT >= 30) {
            Insets in =
                i.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
            v.setPadding(in.left, in.top, in.right, in.bottom);
          }
          return i;
        });
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setBlockNetworkLoads(true);
    web.setWebViewClient(
        new WebViewClient() {
          public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            return true;
          }
        });
    web.addJavascriptInterface(new Bridge(), "Device");
    try {
      web.loadDataWithBaseURL(
          "https://alfred.invalid/",
          read(getAssets().open("index.html")),
          "text/html",
          "utf-8",
          null);
    } catch (Exception e) {
      finish();
    }
  }

  public void onBackPressed() {
    web.evaluateJavascript(
        "back()",
        (r) -> {
          if (!"true".equals(r)) moveTaskToBack(true);
        });
  }

  public void onDestroy() {
    agent.cancelAll();
    if (gemini != null) gemini.cancelAll();
    if (pipeline != null) pipeline.stopPipeline();
    gateway.cancel();
    DeviceControl.stop();
    jobs.shutdownNow();
    if (speaker != null) speaker.shutdown();
    web.destroy();
    super.onDestroy();
  }

  void emit(String name, String value) {
    runOnUiThread(
        () -> {
          if (!isDestroyed())
            web.evaluateJavascript(
                "receive(" + JSONObject.quote(name) + "," + JSONObject.quote(value) + ")", null);
        });
  }

  void open(Intent i) {
    try {
      startActivity(i);
    } catch (Exception ex) {
      emit("error", "open");
    }
  }

  public class Bridge {
    @JavascriptInterface
    public String load() {
      try {
        return Vault.get(Main.this, "data", "{}");
      } catch (Exception e) {
        return "error";
      }
    }

    @JavascriptInterface
    public String share() {
      String x = shared;
      shared = "";
      return x == null ? "" : x.substring(0, Math.min(10000, x.length()));
    }

    @JavascriptInterface
    public boolean store(String data) {
      try {
        new JSONObject(data);
        Vault.set(Main.this, "data", data);
        Reminder.sync(Main.this, false);
        return true;
      } catch (Exception e) {
        return false;
      }
    }

    @JavascriptInterface
    public boolean hasKey(int p) {
      if (p == AgentClient.BUILTIN_GEMINI_ID) return true;
      return key(p, null);
    }

    @JavascriptInterface
    public boolean hasBuiltInAi() {
      return true;
    }

    @JavascriptInterface
    public boolean key(int p, String value) {
      try {
        if (p < 0 || p >= AgentClient.BUILTIN_GEMINI_ID) return false;
        if (value != null) {if(value.length()>4000)return false; Vault.set(Main.this, "k" + p, value);}
        return !Vault.get(Main.this, "k" + p, "").isEmpty();
      } catch (Exception e) {
        return false;
      }
    }

    @JavascriptInterface
    public boolean enabled() {
      return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    @JavascriptInterface
    public void notifyAccess() {
      runOnUiThread(
          () -> {
            if (Build.VERSION.SDK_INT >= 33 && !enabled())
              requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 1);
            else
              open(
                  new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                      .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
          });
    }

    @JavascriptInterface
    public void ask(int p, String model, String q, boolean image, String id) {
      try {
        agent.request(id,new JSONArray().put(new JSONObject().put("id",p).put("model",model)).toString(),q,image,photo,false,arabic());
      }catch(Exception ex){emit(id,"!invalid request");}
    }

    @JavascriptInterface public String route(String json,String mode,String text,boolean image,boolean tool,int preferred){
      try{return agent.route(json,mode,text,image,tool,preferred).toString();}catch(Exception e){return "[]";}
    }
    @JavascriptInterface public void stream(String id,String choices,String text,boolean image,boolean planning){
      agent.request(id,choices,text,image,photo,planning,arabic());
    }
    @JavascriptInterface public void cancel(String id){agent.cancel(id);}
    @JavascriptInterface public String endpoint(int id){
      try{return id>=0&&id<AgentClient.NAMES.length?Vault.get(Main.this,"endpoint"+id,AgentClient.DEFAULTS[id]):"";}
      catch(Exception ex){return "";}
    }
    @JavascriptInterface public boolean endpointSet(int id,String address){
      if(id<3||id>=AgentClient.BUILTIN_GEMINI_ID)return false;
      try{String clean=AgentClient.endpoint(address);if(!clean.equals(Vault.get(Main.this,"endpoint"+id,"")))Vault.set(Main.this,"k"+id,"");Vault.set(Main.this,"endpoint"+id,clean);return true;}catch(Exception e){return false;}
    }
    @JavascriptInterface public String approvalAudit(){
      try{return Vault.get(Main.this,"approval.audit","[]");}catch(Exception e){return "[]";}
    }
    @JavascriptInterface public boolean deviceControlReady(){return DeviceControl.instance!=null;}
    @JavascriptInterface public void deviceControl(String id,String json){DeviceControl.start(Main.this,id,json);}
    @JavascriptInterface public void deviceStop(){DeviceControl.stop();}
    @JavascriptInterface public String gatewayConfig(){return gateway.config();}
    @JavascriptInterface public boolean gatewaySet(String url,String token,String allowed){return gateway.configure(url,token,allowed);}
    @JavascriptInterface public void gatewayRun(String id,String json){gateway.run(id,json);}
    @JavascriptInterface public void gatewayStop(){gateway.cancel();}

    @JavascriptInterface
    public void runCode(String id, String jsCode, String prevResult) {
      if (!id.matches("[A-Za-z0-9_-]{1,80}")) return;
      CodeRunner.runJavaScript(
          Main.this,
          jsCode == null ? "" : jsCode,
          prevResult == null ? "" : prevResult,
          5000L,
          res -> {
            emit("code:" + id, res.toJson().toString());
            return kotlin.Unit.INSTANCE;
          });
    }

    @JavascriptInterface
    public String evalMath(String expr) {
      try {
        double v = SafeMathEvaluator.evaluate(expr);
        return new JSONObject().put("ok", true).put("result", SafeMathEvaluator.format(v)).toString();
      } catch (Exception e) {
        try {
          return new JSONObject().put("ok", false).put("error", e.getMessage() == null ? "error" : e.getMessage()).toString();
        } catch (Exception ignored) {
          return "{\"ok\":false,\"error\":\"error\"}";
        }
      }
    }

    @JavascriptInterface
    public void webSearch(String id, String query) {
      if (!id.matches("[A-Za-z0-9_-]{1,80}") || query == null || query.trim().isEmpty()) {
        emit("search:" + id, "{\"ok\":false,\"error\":\"empty_query\"}");
        return;
      }
      String clean = query.trim();
      approve(
          tr("Allow Google Search?", "السماح بالبحث في جوجل؟"),
          "https://www.google.com/search?q=" + clean,
          () -> searchScraper.search(clean, 15000L, res -> {
            emit("search:" + id, res.toJson().toString());
            return kotlin.Unit.INSTANCE;
          }),
          () -> emit("search:" + id, "{\"ok\":false,\"error\":\"approval_denied\"}"));
    }

    @JavascriptInterface
    public String memoryList(String query, int limit) {
      try {
        JSONArray arr = new JSONArray();
        for (AgentMemoryStore.MemoryEntry item : memoryStore.search(query, limit)) {
          arr.put(item.toJson());
        }
        return arr.toString();
      } catch (Exception e) {
        return "[]";
      }
    }

    @JavascriptInterface
    public String memorySet(String key, String value, String kind) {
      try {
        AgentMemoryStore.MemoryEntry entry = memoryStore.set(key, value, kind);
        return new JSONObject().put("ok", true).put("entry", entry.toJson()).toString();
      } catch (Exception e) {
        try {
          return new JSONObject().put("ok", false).put("error", e.getMessage()).toString();
        } catch (Exception ignored) {
          return "{\"ok\":false}";
        }
      }
    }

    @JavascriptInterface
    public boolean memoryDelete(String key) {
      return memoryStore.delete(key);
    }

    @JavascriptInterface
    public String memoryStats() {
      try {
        return new JSONObject()
            .put("count", memoryStore.count())
            .put("bytes", memoryStore.storageBytes())
            .toString();
      } catch (Exception e) {
        return "{\"count\":0,\"bytes\":0}";
      }
    }

    @JavascriptInterface
    public String macroList() {
      return macroStore.list().toString();
    }

    @JavascriptInterface
    public String macroCreate(String name, String stepsJson) {
      try {
        JSONArray steps = new JSONArray(stepsJson == null ? "[]" : stepsJson);
        return macroStore.create(name, steps).toString();
      } catch (Exception e) {
        return "{}";
      }
    }

    @JavascriptInterface
    public boolean macroDelete(String macroId) {
      return macroStore.delete(macroId);
    }

    @JavascriptInterface
    public void pipelineRun(String id, String title, String stepsJson) {
      if (!id.matches("[A-Za-z0-9_-]{1,80}")) return;
      pipeline.startPipeline(id, title == null ? "" : title, stepsJson == null ? "[]" : stepsJson, arabic());
    }

    @JavascriptInterface
    public void pipelineResume(String id, String runId) {
      if (!id.matches("[A-Za-z0-9_-]{1,80}") || runId == null) return;
      pipeline.resumePipeline(id, runId, arabic());
    }

    @JavascriptInterface
    public void pipelineStop() {
      pipeline.stopPipeline();
    }

    @JavascriptInterface
    public String pipelineHistory() {
      try {
        JSONArray arr = new JSONArray();
        for (PipelineRunRecord r : PipelineStateStore.getInstance(Main.this).listRecentRuns(20)) {
          arr.put(r.toJson());
        }
        return arr.toString();
      } catch (Exception e) {
        return "[]";
      }
    }

    @JavascriptInterface
    public boolean pipelineDelete(String runId) {
      if (runId == null || runId.trim().isEmpty()) return false;
      return PipelineStateStore.getInstance(Main.this).deleteRun(runId.trim());
    }

    @JavascriptInterface
    public String usageSummary() {
      try {
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        UsageEvents log = getSystemService(UsageStatsManager.class)
            .queryEvents(day.getTimeInMillis(), System.currentTimeMillis());
        if (log == null || !log.hasNextEvent()) {
          return new JSONObject().put("ok", false).put("reason", "permission").toString();
        }
        Map<String, Long> start = new HashMap<>(), totals = new HashMap<>();
        UsageEvents.Event e = new UsageEvents.Event();
        while (log.hasNextEvent()) {
          log.getNextEvent(e);
          String pkg = e.getPackageName();
          if (e.getEventType() == 1) start.put(pkg, e.getTimeStamp());
          if (e.getEventType() == 2 && start.containsKey(pkg))
            totals.put(pkg, totals.getOrDefault(pkg, 0L) + e.getTimeStamp() - start.remove(pkg));
        }
        ArrayList<String> order = new ArrayList<>(totals.keySet());
        order.sort((a, b) -> Long.compare(totals.get(b), totals.get(a)));
        JSONArray apps = new JSONArray();
        long totalMins = 0;
        PackageManager pm = getPackageManager();
        for (String pkg : order.subList(0, Math.min(10, order.size()))) {
          String label = pkg;
          try {
            label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
          } catch (Exception ignored) { }
          long mins = totals.get(pkg) / 60000L;
          totalMins += mins;
          apps.put(new JSONObject().put("name", label).put("packageName", pkg).put("minutes", mins));
        }
        return new JSONObject().put("ok", true).put("totalMinutes", totalMins).put("apps", apps).toString();
      } catch (Exception ex) {
        return "{\"ok\":false,\"reason\":\"error\"}";
      }
    }

    @JavascriptInterface public void action(String op, String text, long date) {
      if("discard".equals(op)){photo="";return;}
      if("stop".equals(op)||"voiceStop".equals(op)){runOnUiThread(()->act(op,text,date));return;}
      if(text==null||text.length()>100000)return;
      if(!Arrays.asList("search","map","call","email","export","alarm","event","voice","read","pick","launch","usage","document","file","grant","apps","battery","voiceLive","accessibility").contains(op)){emit("error","unknown");return;}
      String detail=op+"\n"+text+(date>0?"\n"+new java.util.Date(date):"");
      approve(tr("Allow device action?","السماح بإجراء على الجهاز؟"),detail,()->act(op,text,date),()->emit("error","denied"));
    }
  }

  public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(code, permissions, grants);
    try {
      Reminder.sync(this, true);
    } catch (Exception ignored) {
    }
    emit("permission", "");
  }

  void speak(String text) {
    speaker.setLanguage(text.matches("(?s).*[؀-ۿ].*") ? new Locale("ar") : Locale.US);
    if (speaker.speak(
            text.substring(0, Math.min(text.length(), 3900)),
            TextToSpeech.QUEUE_FLUSH,
            null,
            "read")
        == TextToSpeech.ERROR) emit("error", "tts");
  }

  void act(String op, String t, long date) {
    try {
      switch (op) {
        case "accessibility":
          open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
          break;
        case "apps":
          JSONArray apps=new JSONArray();
          PackageManager manager=getPackageManager();
          for(ResolveInfo ri:manager.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)){
            if(apps.length()>=300)break;
            apps.put(new JSONObject().put("name",ri.loadLabel(manager).toString()).put("id",ri.activityInfo.packageName));
          }
          emit("apps",apps.toString());
          break;
        case "battery":
          BatteryManager bm=getSystemService(BatteryManager.class);
          emit("battery",bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)+"%");
          break;
        case "search":
          open(
              new Intent(
                  Intent.ACTION_VIEW,
                  Uri.parse("https://www.google.com/search?q=" + Uri.encode(t))));
          break;
        case "map":
          open(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(t))));
          break;
        case "call":
          open(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", t, null)));
          break;
        case "email":
          open(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?body=" + Uri.encode(t))));
          break;
        case "export":
          open(
              Intent.createChooser(
                  new Intent(Intent.ACTION_SEND)
                      .setType("text/plain")
                      .putExtra(Intent.EXTRA_TEXT, t),
                  "Alfred"));
          break;
        case "alarm":
          Calendar c = Calendar.getInstance();
          c.setTimeInMillis(date);
          open(
              new Intent(AlarmClock.ACTION_SET_ALARM)
                  .putExtra(AlarmClock.EXTRA_HOUR, c.get(Calendar.HOUR_OF_DAY))
                  .putExtra(AlarmClock.EXTRA_MINUTES, c.get(Calendar.MINUTE))
                  .putExtra(AlarmClock.EXTRA_MESSAGE, t)
                  .putExtra(AlarmClock.EXTRA_SKIP_UI, false));
          break;
        case "event":
          open(
              new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                  .putExtra(CalendarContract.Events.TITLE, t)
                  .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, date)
                  .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, date + 3600000));
          break;
        case "voiceStop":
          if(recognizer!=null){recognizer.cancel();recognizer.destroy();recognizer=null;}
          emit("voiceEnded","");
          break;
        case "voiceLive":
          if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},12);
            emit("voiceEnded","");
            break;
          }
          if(!SpeechRecognizer.isRecognitionAvailable(this)){emit("error","voice unavailable");break;}
          if(recognizer!=null){recognizer.cancel();recognizer.destroy();}
          recognizer=SpeechRecognizer.createSpeechRecognizer(this);
          recognizer.setRecognitionListener(new RecognitionListener(){
            public void onReadyForSpeech(Bundle b){emit("voiceListening","");}
            public void onBeginningOfSpeech(){}
            public void onRmsChanged(float r){}
            public void onBufferReceived(byte[] b){}
            public void onEndOfSpeech(){emit("voiceEnded","");}
            public void onError(int e){emit("voiceEnded","");emit("error","voice "+e);}
            void result(Bundle b,String name){ArrayList<String> list=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);if(list!=null&&!list.isEmpty())emit(name,list.get(0));}
            public void onResults(Bundle b){result(b,"voice");emit("voiceEnded","");}
            public void onPartialResults(Bundle b){result(b,"voicePartial");}
            public void onEvent(int e,Bundle b){}
          });
          recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(RecognizerIntent.EXTRA_LANGUAGE,t));
          break;
        case "voice":
          startActivityForResult(
              new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                  .putExtra(
                      RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                      RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                  .putExtra(RecognizerIntent.EXTRA_LANGUAGE, t),
              7);
          break;
        case "read":
          if (ready) speak(t);
          else if (speaker == null)
            speaker =
                new TextToSpeech(
                    this,
                    status -> {
                      ready = status == TextToSpeech.SUCCESS;
                      if (ready) speak(t);
                      else emit("error", "tts");
                    });
          break;
        case "stop":
          if (speaker != null) speaker.stop();
          break;
        case "pick":
          startActivityForResult(
              new Intent(Intent.ACTION_OPEN_DOCUMENT)
                  .addCategory(Intent.CATEGORY_OPENABLE)
                  .setType("image/*"),
              8);
          break;

        case "launch":
          PackageManager pm = getPackageManager();
          for (ResolveInfo info :
              pm.queryIntentActivities(
                  new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (info.activityInfo.packageName.equals(t.trim())
                || info.loadLabel(pm).toString().equalsIgnoreCase(t.trim())) {
              open(
                  new Intent(Intent.ACTION_MAIN)
                      .addCategory(Intent.CATEGORY_LAUNCHER)
                      .setClassName(info.activityInfo.packageName, info.activityInfo.name));
              return;
            }
          }
          emit("error", "app");
          break;
        case "usage":
          Calendar day = Calendar.getInstance();
          day.set(Calendar.HOUR_OF_DAY, 0);
          day.set(Calendar.MINUTE, 0);
          day.set(Calendar.SECOND, 0);
          day.set(Calendar.MILLISECOND, 0);
          UsageEvents log =
              getSystemService(UsageStatsManager.class)
                  .queryEvents(day.getTimeInMillis(), System.currentTimeMillis());
          if (log == null || !log.hasNextEvent()) {
            emit("error", "usage");
            break;
          }
          Map<String, Long> start = new HashMap<>(), totals = new HashMap<>();
          UsageEvents.Event e = new UsageEvents.Event();
          while (log.hasNextEvent()) {
            log.getNextEvent(e);
            String pkg = e.getPackageName();
            if (e.getEventType() == 1) start.put(pkg, e.getTimeStamp());
            if (e.getEventType() == 2 && start.containsKey(pkg))
              totals.put(pkg, totals.getOrDefault(pkg, 0L) + e.getTimeStamp() - start.remove(pkg));
          }
          ArrayList<String> order = new ArrayList<>(totals.keySet());
          order.sort((a, b) -> Long.compare(totals.get(b), totals.get(a)));
          StringBuilder lines = new StringBuilder();
          for (String pkg : order.subList(0, Math.min(10, order.size()))) {
            String label = pkg;
            try {
              label =
                  getPackageManager()
                      .getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))
                      .toString();
            } catch (Exception ignored) {
            }
            lines.append(label + "   " + totals.get(pkg) / 60000 + " min\n");
          }
          emit("usage", lines.toString());
          break;
        case "document":
          startActivityForResult(
              new Intent(Intent.ACTION_OPEN_DOCUMENT)
                  .addCategory(Intent.CATEGORY_OPENABLE)
                  .setType("*/*")
                  .putExtra(
                      Intent.EXTRA_MIME_TYPES,
                      new String[] {
                        "text/*", "application/json", "application/x-ndjson", "application/jsonl"
                      }),
              21);
          break;
        case "file":
          pendingReport = t;
          startActivityForResult(
              new Intent(Intent.ACTION_CREATE_DOCUMENT)
                  .addCategory(Intent.CATEGORY_OPENABLE)
                  .setType("text/plain")
                  .putExtra(Intent.EXTRA_TITLE, "Alfred-report.txt"),
              22);
          break;
        case "grant":
          open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
          break;
      }
    } catch (Exception e) {
      emit("error", "open");
    }
  }

  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code == 21 || code == 22) {
      final String report = pendingReport;
      pendingReport = null;
      if (result != RESULT_OK || data == null) return;
      Uri uri = data.getData();
      if (uri == null || !"content".equals(uri.getScheme())) {
        emit("error", "file");
        return;
      }
      jobs.execute(
          () -> {
            try {
              if (code == 21) {
                String value = read(getContentResolver().openInputStream(uri));
                if (value.length() > 30000 || value.indexOf(0) >= 0) {
                  emit("error", "invalid-file");
                  return;
                }
                emit("document", value);
              } else {
                if (report == null) throw new IOException();
                try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                  stream.write(report.getBytes("UTF-8"));
                }
                emit("saved", "");
              }
            } catch (Exception ex) {
              emit("error", "file");
            }
          });
      return;
    }
    if (result != RESULT_OK || data == null) return;
    if (code == 7) {
      ArrayList<String> a = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
      if (a != null && !a.isEmpty()) emit("voice", a.get(0));
    }
    if (code == 8)
      jobs.execute(
          () -> {
            try {
              Uri uri = data.getData();
              if (!"content".equals(uri.getScheme())) throw new IOException();
              BitmapFactory.Options o = new BitmapFactory.Options();
              o.inJustDecodeBounds = true;
              try (InputStream f = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(f, null, o);
              }
              o.inJustDecodeBounds = false;
              o.inSampleSize = 1;
              while (Math.max(o.outHeight, o.outWidth) / o.inSampleSize > 1280) o.inSampleSize *= 2;
              try (InputStream f = getContentResolver().openInputStream(uri)) {
                Bitmap b = BitmapFactory.decodeStream(f, null, o);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 82, out);
                b.recycle();
                photo = android.util.Base64.encodeToString(out.toByteArray(), 2);
                emit("photo", "");
              }
            } catch (Exception ex) {
              emit("error", "photo");
            }
          });
  }
}
