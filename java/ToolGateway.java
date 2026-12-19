package app.stark.alfred;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Opt-in JSON tool service. No discovered URLs, arbitrary shell, or implicit credential access. */
final class ToolGateway {
  final Main host;
  volatile HttpURLConnection connection;
  volatile boolean busy=false,cancelled=false;
  ToolGateway(Main h){host=h;}
  String config(){
    try{return new JSONObject().put("url",Vault.get(host,"tool.url","")).put("allowed",Vault.get(host,"tool.allowed","")).put("hasToken",!Vault.get(host,"tool.token","").isEmpty()).toString();}
    catch(Exception e){return "{}";}
  }
  boolean configure(String url,String token,String allowed){
    try{
      if(busy||allowed.length()>1000||token.length()>4000)return false;
      if(url.trim().isEmpty()){Vault.set(host,"tool.url","");Vault.set(host,"tool.token","");Vault.set(host,"tool.allowed","");return true;}
      String clean=AgentClient.endpoint(url.trim());
      for(String name:allowed.split(","))if(!name.trim().matches("[A-Za-z][A-Za-z0-9_.-]{0,79}"))return false;
      if(!clean.equals(Vault.get(host,"tool.url","")))Vault.set(host,"tool.token","");Vault.set(host,"tool.url",clean);Vault.set(host,"tool.allowed",allowed);
      if(!token.isEmpty())Vault.set(host,"tool.token",token);
      return true;
    }catch(Exception e){return false;}
  }
  synchronized void run(String id,String raw){
    if(busy||raw.length()>16000||!id.matches("[A-Za-z0-9_-]{1,80}")){host.emit(id,"!gateway busy or invalid");return;}
    try{
      JSONObject input=new JSONObject(raw);
      String tool=input.getString("tool");JSONObject args=input.getJSONObject("arguments");
      if(input.length()!=2||!tool.matches("[A-Za-z][A-Za-z0-9_.-]{0,79}"))throw new IllegalArgumentException();
      boolean allowed=false;
      for(String x:Vault.get(host,"tool.allowed","").split(","))if(tool.equals(x.trim()))allowed=true;
      if(!allowed){host.emit(id,"!tool not allowed");return;}
      final String url=AgentClient.endpoint(Vault.get(host,"tool.url",""));
      final String token=Vault.get(host,"tool.token","");
      final String body=new JSONObject().put("tool",tool).put("arguments",args).toString();
      busy=true;cancelled=false;
      host.approve(host.tr("Allow external tool?","السماح بأداة خارجية؟"),url+"\n"+body,
        ()->{if(!cancelled)host.jobs.execute(()->execute(id,url,token,body));else busy=false;},
        ()->{busy=false;host.emit(id,"!approval denied");});
    }catch(Exception ex){host.emit(id,"!configure tool endpoint and allowlist");}
  }
  void execute(String id,String url,String token,String body){
    try{
      if(cancelled)return;
      HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();connection=c;if(cancelled)return;c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(60000);
      c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
      if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
      try(OutputStream os=c.getOutputStream()){os.write(body.getBytes(StandardCharsets.UTF_8));}
      int code=c.getResponseCode();
      if(cancelled)host.emit(id,"!cancelled; remote status unknown");
      else if(code>=200&&code<300)host.emit(id,"="+Main.read(c.getInputStream()));
      else host.emit(id,"!HTTP "+code+"; remote status unknown");
    }catch(Exception e){host.emit(id,cancelled?"!cancelled; remote status unknown":"!tool connection failed; remote status unknown");}
    finally{HttpURLConnection c=connection;connection=null;if(c!=null)c.disconnect();busy=false;}
  }
  void cancel(){cancelled=true;HttpURLConnection c=connection;if(c!=null)c.disconnect();}
}
