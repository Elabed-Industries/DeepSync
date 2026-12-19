"""Host browser test with mock native bridge; no network or phone actions."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright
root=Path(__file__).resolve().parents[1]
with sync_playwright() as pw:
 b=pw.chromium.launch(executable_path=os.environ.get("CHROMIUM","/usr/bin/chromium"),args=["--no-sandbox"])
 p=b.new_page(viewport={"width":390,"height":844},locale="en-US")
 errors=[];p.on("pageerror",lambda e:errors.append(str(e)))
 p.add_init_script("""window.calls=[];window.actions=[];window.cancelled=[];window.Device={load:()=>JSON.stringify({models:['fast','smart','','','']}),store:s=>{window.state=JSON.parse(s);return true},share:()=>'',enabled:()=>true,hasKey:i=>i===0||i===1,route:()=>JSON.stringify([1,0]),stream:(...a)=>calls.push(a),cancel:id=>{cancelled.push(id);receive(id,'!cancelled')},action:(...a)=>actions.push(a),gatewayConfig:()=>JSON.stringify({allowed:'portal.ping'}),gatewayRun:(...a)=>calls.push(a),gatewayStop:()=>{},deviceControlReady:()=>true,deviceControl:(...a)=>calls.push(a),deviceStop:()=>{}}""")
 p.goto((root/"assets/index.html").as_uri())
 def click(name):p.get_by_role("button",name=name,exact=True).first.click(timeout=2000)
 p.fill("#q","Analyze task");click("Send");assert p.evaluate("calls.length") == 0
 assert "Fallback" in p.inner_text("dialog");click("Send now")
 assert p.evaluate("JSON.parse(calls[0][1]).map(x=>x.id)") == [1,0]
 p.evaluate("receive(calls[0][0],'@DeepSeek / smart');receive(calls[0][0],'+real');receive(calls[0][0],'+ time')")
 assert "real time" in p.inner_text("main")
 click("Stop request");assert p.evaluate("cancelled.length") == 1
 click("Tools");click("Device control");p.fill("dialog textarea",'{"package":"com.example.app","op":"observe"}');assert p.evaluate("calls.length")==1
 click("Review and execute");assert p.evaluate("JSON.parse(calls[1][1]).op")=="observe"
 p.evaluate("receive(calls[1][0],'={\"visible_labels\":[\"Example\"]}')")
 assert "Example" in p.inner_text("main")
 click("Tools");click("Routines");click("New routine")
 p.fill('[placeholder="Routine name"]',"Local batch")
 p.fill('[placeholder="Details"]',"Approved task");click("Add step")
 p.locator("dialog select").last.select_option("notes");p.locator('[placeholder="Details"]').last.fill("Approved note")
 click("Save routine");click("Run approved local steps");assert p.evaluate("state.tasks.length")==0
 click("Approve and run");p.wait_for_timeout(600);assert p.evaluate("state.tasks.length===1&&state.notes.length===1&&state.routines[0].pos===2")
 assert not errors,errors
 p.screenshot(path=str(root/"tests"/"ui-check.png"))
 b.close()
 print("New routing, streaming, cancellation, device review and local workflow UI passed")
