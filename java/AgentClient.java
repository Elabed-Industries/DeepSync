package app.stark.alfred;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** One approval covers only the displayed payload and named fallback destinations. */
final class AgentClient {
  static final int BUILTIN_GEMINI_ID = 5;
  static final String[] NAMES={"OpenAI","DeepSeek","Gemini (Key)","Qwen","Custom","Gemini (Built-in)"};
  static final String[] DEFAULTS={"https://api.openai.com/v1/chat/completions","https://api.deepseek.com/chat/completions","https://generativelanguage.googleapis.com/v1beta/openai/chat/completions","","","firebase-ai-logic"};
  final Main host;
  final ConcurrentHashMap<String,Run> active=new ConcurrentHashMap<>();
  final Map<Integer,Double> latency=new ConcurrentHashMap<>();
  AgentClient(Main h){host=h;}
  static class Run {
    volatile boolean cancelled;
    volatile HttpURLConnection connection;
    void cancel(){cancelled=true;HttpURLConnection c=connection;if(c!=null)c.disconnect();}
  }
  static String endpoint(String s) throws Exception {
    URI uri=new URI(s);
    if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getQuery()!=null||s.length()>500)
      throw new IllegalArgumentException("HTTPS endpoint required (no credentials, query or fragment)");
    return uri.toASCIIString();
  }
  String endpoint(int id)throws Exception{
    if(id==BUILTIN_GEMINI_ID)return DEFAULTS[BUILTIN_GEMINI_ID];
    return endpoint(Vault.get(host,"endpoint"+id,DEFAULTS[id]));
  }
  boolean configured(int id){
    if(id==BUILTIN_GEMINI_ID)return host.gemini!=null;
    try{return id>=0&&id<BUILTIN_GEMINI_ID&&!Vault.get(host,"k"+id,"").isEmpty()&&!endpoint(id).isEmpty();}
    catch(Exception e){return false;}
  }
  JSONArray route(String json,String mode,String text,boolean image,boolean tools,int preferred)throws Exception{
    JSONArray in=new JSONArray(json);List<RoutePolicy.Candidate> all=new ArrayList<>();Set<Integer> seen=new HashSet<>();
    for(int i=0;i<Math.min(in.length(),NAMES.length);i++){
      JSONObject x=in.getJSONObject(i);int id=x.getInt("id");
      if(!configured(id)||!seen.add(id)||!validModel(x.optString("model")))continue;
      all.add(new RoutePolicy.Candidate(id,x.optInt("quality",3),x.optInt("speed",3),x.optInt("cost",3),x.optBoolean("vision"),x.optBoolean("tools",true)));
    }
    JSONArray out=new JSONArray();
    for(RoutePolicy.Candidate c:RoutePolicy.rank(all,mode,text,image,tools,preferred,latency))out.put(c.id);
    return out;
  }
  static boolean validModel(String m){return m.matches("[a-zA-Z0-9_.:/-]{1,120}");}
  void cancel(String id){
    Run r=active.remove(id);
    if(r!=null){r.cancel();host.emit(id,"!cancelled");}
    if(host.gemini!=null)host.gemini.cancel(id);
  }
  void cancelAll(){
    for(String id:new ArrayList<>(active.keySet()))cancel(id);
    if(host.gemini!=null)host.gemini.cancelAll();
  }
  void request(String id,String raw,String question,boolean image,String picture,boolean agent,boolean arabic){
    if(!id.matches("[A-Za-z0-9_-]{1,80}")||question.trim().isEmpty()||question.length()>35000||image&&picture.isEmpty()||active.size()>=3){host.emit(id,"!invalid request");return;}
    final List<JSONObject> choices=new ArrayList<>();
    try{
      JSONArray arr=new JSONArray(raw);Set<Integer> used=new HashSet<>();
      for(int i=0;i<Math.min(3,arr.length());i++){
        JSONObject x=arr.getJSONObject(i);int p=x.getInt("id");String model=x.getString("model");
        if(!configured(p)||!validModel(model)||!used.add(p)) throw new IllegalArgumentException();
        choices.add(new JSONObject().put("id",p).put("model",model).put("url",p==BUILTIN_GEMINI_ID?"Firebase AI Logic":endpoint(p)).put("key",p==BUILTIN_GEMINI_ID?"":Vault.get(host,"k"+p,"")));
      }
      if(choices.isEmpty())throw new IllegalArgumentException();
    }catch(Exception e){host.emit(id,"!configure provider");return;}
    if(choices.get(0).optInt("id")==BUILTIN_GEMINI_ID&&host.gemini!=null){
      host.gemini.request(id,choices.get(0).optString("model"),question,image,picture,agent,arabic);
      return;
    }
    Run run=new Run();if(active.putIfAbsent(id,run)!=null)return;
    StringBuilder detail=new StringBuilder();
    for(JSONObject c:choices)detail.append(NAMES[c.optInt("id")]).append(" / ").append(c.optString("model")).append("\n").append(c.optString("url")).append("\n");
    detail.append("\n").append(image?"Selected image + text\n":"Text only\n").append(agent?"Agent planning instructions included.\n":"").append("\n").append(question);
    host.approve(arabic?"السماح بطلب الذكاء الاصطناعي؟":"Allow AI request?",detail.toString(),
      ()->{if(!run.cancelled)host.jobs.execute(()->execute(id,run,choices,question,image,picture,agent,arabic));},
      ()->finish(id,run,"!approval denied or unavailable"));
  }
  void finish(String id,Run r,String event){if(active.remove(id,r)&&!r.cancelled)host.emit(id,event);}
  void execute(String id,Run run,List<JSONObject> choices,String question,boolean image,String picture,boolean agent,boolean arabic){
    String failure="no provider";
    for(JSONObject choice:choices){
      if(run.cancelled)return;
      int p=choice.optInt("id");long start=System.currentTimeMillis();StringBuilder answer=new StringBuilder();
      host.emit(id,"@"+NAMES[p]+" / "+choice.optString("model"));
      if(p==BUILTIN_GEMINI_ID&&host.gemini!=null&&!image){
        try{
          String sys=arabic?"Reply in Arabic unless the user requests otherwise.":"Reply in English unless the user requests otherwise.";
          String res=host.gemini.generateDirectFuture(question,sys).get(65,TimeUnit.SECONDS);
          if(run.cancelled)return;
          latency.merge(p,(double)(System.currentTimeMillis()-start),(a,b)->a*.7+b*.3);
          finish(id,run,"="+res);return;
        }catch(Exception ex){
          failure="Built-in Gemini error";
          continue;
        }
      }
      try{
        JSONObject payload=payload(choice.optString("model"),question,image,picture,agent,arabic);
        HttpURLConnection c=(HttpURLConnection)new URL(choice.optString("url")).openConnection();
        run.connection=c;if(run.cancelled)return;c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(60000);
        c.setRequestMethod("POST");c.setRequestProperty("Authorization","Bearer "+choice.optString("key"));
        c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","text/event-stream, application/json");
        c.setDoOutput(true);
        if(run.cancelled)return;try(OutputStream os=c.getOutputStream()){if(!run.cancelled)os.write(payload.toString().getBytes(StandardCharsets.UTF_8));}
        if(run.cancelled)return;
        int status=c.getResponseCode();
        if(status!=200){
          failure="HTTP "+status+" ("+NAMES[p]+")";
          if(status==408||status==429||status>=500)continue;
          break;
        }
        latency.merge(p,(double)(System.currentTimeMillis()-start),(a,b)->a*.7+b*.3);
        String type=c.getContentType();
        if(type!=null&&type.toLowerCase(Locale.ROOT).contains("text/event-stream")){
          boolean terminal=EventStream.read(c.getInputStream(),v->{
            if(run.cancelled)return true;
            if("[DONE]".equals(v.trim()))return true;
            JSONObject packet=new JSONObject(v);
            if(packet.has("error"))throw new IOException("provider stream error");
            JSONArray cs=packet.optJSONArray("choices");if(cs==null||cs.length()==0)return false;
            JSONObject x=cs.getJSONObject(0);JSONObject delta=x.optJSONObject("delta");
            if(delta!=null&&!delta.isNull("content")){String chunk=delta.optString("content","");if(!chunk.isEmpty()){append(answer,chunk);host.emit(id,"+"+chunk);}}
            if(!x.isNull("finish_reason")&&x.has("finish_reason")){
              String reason=x.optString("finish_reason");
              if("length".equals(reason)||"content_filter".equals(reason))throw new IOException("response incomplete");
              return true;
            }
            return false;
          });
          if(!terminal&&!run.cancelled)throw new IOException("stream interrupted");
        }else{
          JSONObject j=new JSONObject(Main.read(c.getInputStream()));
          append(answer,j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content"));
        }
        if(run.cancelled)return;
        if(answer.length()==0)throw new IOException("empty response");
        finish(id,run,"="+answer);return;
      }catch(Exception ex){
        failure="connection or response interrupted ("+NAMES[p]+")";
        if(answer.length()>0){finish(id,run,"!"+failure+"\n"+answer);return;}
      }finally{HttpURLConnection c=run.connection;run.connection=null;if(c!=null)c.disconnect();}
    }
    finish(id,run,"!"+failure);
  }
  static void append(StringBuilder b,String text)throws IOException{if(b.length()+text.length()>100000)throw new IOException("response limit");b.append(text);}
  static JSONObject payload(String model,String question,boolean image,String picture,boolean agent,boolean arabic)throws Exception{
    JSONArray msgs=new JSONArray();
    String instruction=arabic?"Reply in Arabic unless the user requests otherwise.":"Reply in English unless the user requests otherwise.";
    if(agent)instruction+=" If the user asks for actions, propose JSON only with title and steps; each step must have op and string value. Allowed: tasks, notes, pause (milliseconds 0–10000), speak, search, map, launch, email, guide, api, device. device value is JSON with package and op (observe, clickText with text, tap with x/y, swipe with x/y/x2/y2, back); one action only, no passwords, payments or security prompts. api value is a JSON string with tool and arguments; never execute or claim execution. Do not request secrets. If no action is needed, respond normally. User approval is required.";
    msgs.put(new JSONObject().put("role","system").put("content",instruction));
    Object content=question;
    if(image)content=new JSONArray().put(new JSONObject().put("type","text").put("text",question)).put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url","data:image/jpeg;base64,"+picture)));
    msgs.put(new JSONObject().put("role","user").put("content",content));
    return new JSONObject().put("model",model).put("messages",msgs).put("stream",true);
  }
}
