"""DeepSync optional HTTPS tool gateway. Python 3.11+. Never accepts arbitrary shell, paths, or Python code."""
import argparse, asyncio, hmac, http.server, json, os, re, shutil, ssl, subprocess, sys
from pathlib import Path
ROOT=Path(__file__).resolve().parent
sys.path.insert(0,str(ROOT/"sources/portal/src"))
CATALOG={
 "system.capabilities":"List enabled companion tools.",
 "portal.ping":"Check configured DroidRun Portal connection.",
 "portal.apps":"List launcher-visible apps via Portal.",
 "portal.launch":"Launch an explicitly allowlisted app ID.",
 "portal.state":"Get simplified device UI state for approved work following.",
 "portal.phone_state":"Get device status for approved work following.",
 "portal.tap":"Perform one approved coordinate tap.",
 "portal.swipe":"Perform one approved coordinate swipe.",
 "portal.stop_app":"Stop an explicitly allowlisted app ID.",
 "python.run":"Run the fixed DeepSync planner, report, or aggregate analyzer on a staged JSON file.",
 "recording.inspect":"Validate a staged MobileRun schema-3 JSONL recording and produce a reviewed DeepSync plan.",
 "hermes.inspect":"Read headers from a staged Hermes bytecode file.",
 "jadx.version":"Check availability of the configured JADX executable.",
 "jadx.decompile":"Decompile a staged APK/Dex you have permission to inspect; output remains in companion workspace."
}
class Rejected(ValueError): pass

class Tools:
 def __init__(self,stage,allowed,apps=(),portal_factory=None,jadx=None):
  self.stage=Path(stage).resolve();self.allowed=set(allowed)|{"system.capabilities"};self.apps=set(apps)
  self.portal_factory=portal_factory;self.jadx=jadx
  self.stage.mkdir(parents=True,exist_ok=True)
 def file(self,name,suffixes):
  if not isinstance(name,str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,150}",name):raise Rejected("Use a staged filename, not a path.")
  p=self.stage/name
  if p.is_symlink() or not p.is_file() or p.resolve().parent!=self.stage or p.suffix.lower() not in suffixes or p.stat().st_size>100_000_000:raise Rejected("File missing, unsupported or too large")
  return p
 def portal(self):
  if self.portal_factory:return self.portal_factory()
  from droidrun_agent import PortalHTTPClient
  token=os.environ.get("PORTAL_TOKEN","")
  if not token:raise Rejected("PORTAL_TOKEN is not configured")
  # Portal is a local service, never a URL supplied by the model.
  return PortalHTTPClient("http://127.0.0.1:8080",token,timeout=10)
 async def portal_call(self,tool,args):
  async with self.portal() as client:
   if tool=="portal.ping" and not args:return await client.ping()
   if tool=="portal.apps" and not args:return await client.get_packages()
   if tool=="portal.state" and not args:return await client.get_state()
   if tool=="portal.phone_state" and not args:return await client.get_phone_state()
   if tool in {"portal.launch","portal.stop_app"} and set(args)=={"app_id"}:
    app=args["app_id"]
    if not isinstance(app,str) or app not in self.apps:raise Rejected("App not in local launch allowlist")
    if tool=="portal.launch":return await client.start_app(app)
    return await client.stop_app(app)
   if tool=="portal.tap" and set(args)=={"x","y"}:
    return await client.tap(self.coordinate(args["x"]),self.coordinate(args["y"]))
   if tool=="portal.swipe" and set(args)=={"start_x","start_y","end_x","end_y","duration"}:
    duration=args["duration"]
    if type(duration) is not int or not 0<=duration<=5000:raise Rejected("Invalid swipe duration")
    x1=self.coordinate(args["start_x"]);y1=self.coordinate(args["start_y"])
    x2=self.coordinate(args["end_x"]);y2=self.coordinate(args["end_y"])
    return await client.swipe(x1,y1,x2,y2,duration)
   raise Rejected("Invalid Portal arguments")
 def coordinate(self,value):
  if type(value) is not int or not 0<=value<=10000:raise Rejected("Invalid coordinate")
  return value
 def dispatch(self,tool,args):
  if tool not in self.allowed or tool not in CATALOG:raise Rejected("Tool not enabled")
  if not isinstance(args,dict):raise Rejected("arguments must be an object")
  if tool=="system.capabilities" and not args:return {x:CATALOG[x] for x in sorted(self.allowed) if x in CATALOG}
  if tool.startswith("portal."):return asyncio.run(self.portal_call(tool,args))
  if tool=="recording.inspect" and set(args)=={"file"}:
   file=self.file(args["file"],{".jsonl"})
   steps=[]
   if file.stat().st_size>120000:raise Rejected("Recording too large")
   for n,line in enumerate(file.read_text("utf-8").splitlines(),1):
    if not line.strip():continue
    obj=json.loads(line)
    if obj.get("schema_version")!=3 or obj.get("i")!=n or not isinstance(obj.get("args"),dict):raise Rejected("Unsupported schema or sequence")
    a=obj["args"];op=obj.get("action")
    if op=="start_app" and isinstance(a.get("app_id"),str) and not a.get("activity"):steps.append({"op":"launch","value":a["app_id"]})
    elif op=="wait" and type(a.get("seconds")) in (float,int) and 0<=a["seconds"]<=10:steps.append({"op":"pause","value":str(round(a["seconds"]*1000))})
    elif op in {"tap","swipe","drag"}:steps.append({"op":"guide","value":op+" "+json.dumps(a,ensure_ascii=False)[:900]})
    else:raise Rejected("Unsupported action; recording not executed")
    if len(steps)>15:raise Rejected("Maximum 15 steps")
   if not steps:raise Rejected("Empty recording")
   return {"title":"Imported recording","steps":steps}
  if tool=="hermes.inspect" and set(args)=={"file"}:
   file=self.file(args["file"],{".hbc",".bundle"})
   entry=ROOT/"sources/bytecode-tools/src/hermes_dec/parsers/hbc_file_parser.py"
   return self.process([sys.executable,str(entry),str(file)],20)
  if tool=="jadx.version" and not args:
   if not self.jadx:raise Rejected("Configure --jadx with a trusted installed executable")
   return self.process([self.jadx,"--version"],10)
  if tool=="jadx.decompile" and set(args)=={"file"}:
   if not self.jadx:raise Rejected("JADX not installed")
   file=self.file(args["file"],{".apk",".dex"})
   import uuid
   out=self.stage/("jadx-"+uuid.uuid4().hex)
   result=self.process([self.jadx,"-d",str(out),str(file)],120)
   result["output_directory"]=out.name;return result
  if tool=="python.run" and set(args)=={"file","command"}:
   if not isinstance(args["command"],str) or args["command"] not in {"plan","report","analyze"}:raise Rejected("Unsupported Python command")
   file=self.file(args["file"],{".json"})
   return self.process([sys.executable,"-I","-S",str(ROOT/"deepsync_tasks.py"),args["command"],file.name],30)
  raise Rejected("Invalid tool arguments")
 def process(self,argv,timeout):
  # Fixed executable and parameters only. Do not run as an administrator.
  import tempfile
  with tempfile.TemporaryFile(dir=self.stage) as output:
   process=subprocess.run(argv,cwd=self.stage,stdout=output,stderr=subprocess.STDOUT,timeout=timeout,check=False,env={k:v for k,v in os.environ.items() if "TOKEN" not in k and "KEY" not in k and "SECRET" not in k})
   output.seek(0)
   return {"exit_code":process.returncode,"output":output.read(32000).decode("utf-8","replace")}
class Server(http.server.HTTPServer):
 def __init__(self,addr,tools,token):
  self.tools=tools;self.token=token;super().__init__(addr,Handler)
class Handler(http.server.BaseHTTPRequestHandler):
 def setup(self):
  super().setup();self.connection.settimeout(15)
 def log_message(self,*args):pass # Never log tokens, inputs or results.
 def reply(self,status,result):
  body=json.dumps(result,ensure_ascii=False,default=str).encode()
  if len(body)>1_000_000:status=413;body=b'{"error":"Result too large"}'
  self.send_response(status);self.send_header("Content-Type","application/json");self.send_header("Content-Length",str(len(body)));self.end_headers();self.wfile.write(body)
 def do_POST(self):
  if self.path!="/tools":return self.reply(404,{"error":"Not found"})
  if not hmac.compare_digest(self.headers.get("Authorization",""),"Bearer "+self.server.token):return self.reply(401,{"error":"Unauthorized"})
  try:
   length=int(self.headers.get("Content-Length","0"))
   if not 1<=length<=16000:raise Rejected("Invalid body length")
   obj=json.loads(self.rfile.read(length))
   if not isinstance(obj,dict) or set(obj)!={"tool","arguments"} or not isinstance(obj["tool"],str):raise Rejected("Expected tool and arguments")
   result=self.server.tools.dispatch(obj["tool"],obj["arguments"])
   self.reply(200,result)
  except (Rejected,ValueError,TypeError,KeyError) as exc:self.reply(400,{"error":str(exc)[:200]})
  except subprocess.TimeoutExpired:self.reply(504,{"error":"Tool timed out; check local workspace"})
  except Exception:self.reply(502,{"error":"Tool failed; check companion setup"})
def main():
 p=argparse.ArgumentParser(description=__doc__)
 p.add_argument("--bind",default="127.0.0.1");p.add_argument("--port",type=int,default=8443)
 p.add_argument("--cert",required=True);p.add_argument("--key",required=True);p.add_argument("--stage",default="staged")
 p.add_argument("--enable",choices=sorted(CATALOG),action="append",default=[])
 p.add_argument("--app",action="append",default=[]);p.add_argument("--jadx")
 a=p.parse_args()
 token=os.environ.get("DEEPSYNC_TOOL_TOKEN") or os.environ.get("ALFRED_TOOL_TOKEN","")
 if len(token)<32:raise SystemExit("Set a strong DEEPSYNC_TOOL_TOKEN or legacy ALFRED_TOOL_TOKEN (at least 32 characters).")
 if a.jadx:
  a.jadx=shutil.which(a.jadx)
  if not a.jadx:raise SystemExit("JADX executable not found")
 if {"portal.launch","portal.stop_app"}.intersection(a.enable) and not a.app:raise SystemExit("Provide --app for explicitly allowed package IDs")
 server=Server((a.bind,a.port),Tools(a.stage,a.enable,a.app,jadx=a.jadx),token)
 ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);ctx.minimum_version=ssl.TLSVersion.TLSv1_2;ctx.load_cert_chain(a.cert,a.key)
 server.socket=ctx.wrap_socket(server.socket,server_side=True)
 print("DeepSync companion ready; tools:",", ".join(sorted(server.tools.allowed)),flush=True)
 try:server.serve_forever()
 except KeyboardInterrupt:pass
 finally:server.server_close()
if __name__=="__main__":main()
