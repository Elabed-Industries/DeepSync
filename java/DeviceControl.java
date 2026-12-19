package app.stark.alfred;

import android.accessibilityservice.*;
import android.content.*;
import android.graphics.Path;
import android.os.*;
import android.view.accessibility.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** A bounded, explicitly approved single action, with target-package verification. */
public class DeviceControl extends AccessibilityService {
  static volatile DeviceControl instance;
  static volatile boolean cancelled;
  static final AtomicBoolean running=new AtomicBoolean();
  @Override protected void onServiceConnected(){instance=this;}
  @Override public void onAccessibilityEvent(AccessibilityEvent event){} // no background collection
  @Override public void onInterrupt(){stop();}
  @Override public void onDestroy(){instance=null;stop();super.onDestroy();}
  static void stop(){cancelled=true;}
  static boolean targetAllowed(String pkg){
    return pkg.matches("[A-Za-z][A-Za-z0-9_.]{2,180}")&&!pkg.equals("app.stark.alfred")&&!pkg.startsWith("com.android.settings")&&!pkg.startsWith("com.android.systemui")&&!pkg.contains("permissioncontroller")&&!pkg.contains("packageinstaller")&&!pkg.contains("inputmethod")&&!pkg.contains("authenticator")&&!pkg.contains("password");
  }
  static void start(Main host,String id,String raw){
    if(!id.matches("[A-Za-z0-9_-]{1,80}")||raw.length()>3000){host.emit(id,"!invalid control request");return;}
    final JSONObject request;final String pkg;final String op;
    try{
      request=new JSONObject(raw);pkg=request.getString("package");op=request.getString("op");
      if(!targetAllowed(pkg)||!java.util.Arrays.asList("observe","tap","swipe","clickText","back").contains(op))throw new Exception();
      if(instance==null)throw new Exception();
      if(host.getPackageManager().getLaunchIntentForPackage(pkg)==null)throw new Exception();
      if("tap".equals(op)||"swipe".equals(op)){coordinate(request,"x");coordinate(request,"y");}
      if("swipe".equals(op)){coordinate(request,"x2");coordinate(request,"y2");}
      if("clickText".equals(op)&&(request.getString("text").trim().isEmpty()||request.getString("text").length()>150))throw new Exception();
    }catch(Exception e){host.emit(id,"!invalid target/action or accessibility not enabled");return;}
    host.approve(host.tr("Approve one device action?","الموافقة على إجراء واحد؟"),request.toString(),()->{
      DeviceControl service=instance;
      if(service==null||!running.compareAndSet(false,true)){host.emit(id,"!device control unavailable or busy");return;}
      cancelled=false;
      try{
        host.startActivity(host.getPackageManager().getLaunchIntentForPackage(pkg));
        new Handler(Looper.getMainLooper()).postDelayed(()->service.perform(host,id,pkg,op,request),1800);
      }catch(Exception e){running.set(false);host.emit(id,"!could not open target");}
    },()->host.emit(id,"!approval denied"));
  }
  static int coordinate(JSONObject o,String k)throws Exception{int x=o.getInt(k);if(x<0||x>10000)throw new Exception();return x;}
  void result(Main host,String id,String msg){running.set(false);host.emit(id,msg);}
  void perform(Main host,String id,String pkg,String op,JSONObject r){
    AccessibilityNodeInfo root=null;
    try{
      if(cancelled||instance!=this){result(host,id,"!cancelled");return;}
      root=getRootInActiveWindow();
      if(root==null||!pkg.contentEquals(root.getPackageName())||containsPassword(root,0,new int[]{0})){
        result(host,id,"!target not active or sensitive input detected");return;
      }
      if("observe".equals(op)){
        JSONArray labels=new JSONArray();collect(root,labels,0,new int[]{0});
        result(host,id,"="+new JSONObject().put("package",pkg).put("visible_labels",labels));return;
      }
      if("clickText".equals(op)){
        java.util.List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByText(r.getString("text"));
        int matches=0;AccessibilityNodeInfo chosen=null;
        for(AccessibilityNodeInfo n:nodes)if(n.isVisibleToUser()&&!n.isPassword()&&n.isClickable()&&(r.getString("text").contentEquals(n.getText()==null?"":n.getText())||r.getString("text").contentEquals(n.getContentDescription()==null?"":n.getContentDescription()))){matches++;chosen=n;}
        boolean performed=matches==1&&!cancelled&&chosen.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for(AccessibilityNodeInfo n:nodes)n.recycle();
        result(host,id,performed?"=Click dispatched; verify the result in the target app.":"!unique clickable text not found");return;
      }
      if("back".equals(op)){result(host,id,!cancelled&&performGlobalAction(GLOBAL_ACTION_BACK)?"=Back dispatched":"!back unavailable");return;}
      int x=coordinate(r,"x"),y=coordinate(r,"y"),w=getResources().getDisplayMetrics().widthPixels,h=getResources().getDisplayMetrics().heightPixels;
      if(x>=w||y>=h)throw new Exception();
      Path path=new Path();path.moveTo(x,y);
      if("swipe".equals(op)){int x2=coordinate(r,"x2"),y2=coordinate(r,"y2");if(x2>=w||y2>=h)throw new Exception();path.lineTo(x2,y2);}
      GestureDescription g=new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,"swipe".equals(op)?350:80)).build();
      if(cancelled||!dispatchGesture(g,new GestureResultCallback(){
        @Override public void onCompleted(GestureDescription d){result(host,id,"=Gesture dispatched; verify the result in the target app.");}
        @Override public void onCancelled(GestureDescription d){result(host,id,"!gesture cancelled");}
      },null))result(host,id,"!gesture not dispatched");
    }catch(Exception ex){result(host,id,"!device control failed");}
    finally{if(root!=null)root.recycle();}
  }
  boolean containsPassword(AccessibilityNodeInfo node,int depth,int[] seen){
    if(node==null)return false;if(node.isPassword()||depth>22||++seen[0]>700)return true;
    for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo c=node.getChild(i);if(c!=null){boolean found=containsPassword(c,depth+1,seen);c.recycle();if(found)return true;}}
    return false;
  }
  void collect(AccessibilityNodeInfo node,JSONArray labels,int depth,int[] seen)throws JSONException{
    if(node==null||depth>20||++seen[0]>500||labels.length()>=100||node.isPassword())return;
    if(node.isVisibleToUser()&&!node.isEditable()){
      CharSequence text=node.getText();if(text==null)text=node.getContentDescription();
      if(text!=null&&text.length()>0)labels.put(text.toString().substring(0,Math.min(180,text.length())));
    }
    for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo c=node.getChild(i);if(c!=null){collect(c,labels,depth+1,seen);c.recycle();}}
  }
}
