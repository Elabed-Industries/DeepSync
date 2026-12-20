import json, os, sys, tempfile, unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from companion import Tools, Rejected
class Portal:
 async def __aenter__(self):return self
 async def __aexit__(self,*args):pass
 async def ping(self):return {"alive":True}
 async def get_packages(self):return [{"package":"com.example"}]
 async def start_app(self,p):return {"launched":p}
 async def stop_app(self,p):return {"stopped":p}
 async def get_state(self):return {"state":"ready"}
 async def get_phone_state(self):return {"phone":"ready"}
 async def tap(self,x,y):return {"tapped":[x,y]}
 async def swipe(self,x1,y1,x2,y2,duration):return {"swiped":[x1,y1,x2,y2,duration]}
class CompanionTests(unittest.TestCase):
 def setUp(self):
  self.temp=tempfile.TemporaryDirectory(dir=os.environ.get("TMPDIR"))
  self.stage=Path(self.temp.name)
  self.tools=Tools(self.stage,["portal.ping","portal.apps","portal.launch","portal.stop_app","portal.state","portal.phone_state","portal.tap","portal.swipe","recording.inspect","python.run"],["com.example"],portal_factory=Portal)
 def tearDown(self):self.temp.cleanup()
 def test_portal(self):
  self.assertTrue(self.tools.dispatch("portal.ping",{})["alive"])
  self.assertEqual(self.tools.dispatch("portal.apps",{})[0]["package"],"com.example")
  self.assertEqual(self.tools.dispatch("portal.launch",{"app_id":"com.example"})["launched"],"com.example")
  with self.assertRaises(Rejected):self.tools.dispatch("portal.launch",{"app_id":"com.other"})
 def test_device_tools(self):
  self.assertEqual(self.tools.dispatch("portal.state",{})["state"],"ready")
  self.assertEqual(self.tools.dispatch("portal.phone_state",{})["phone"],"ready")
  self.assertEqual(self.tools.dispatch("portal.tap",{"x":10,"y":20})["tapped"],[10,20])
  self.assertEqual(self.tools.dispatch("portal.swipe",{"start_x":1,"start_y":2,"end_x":3,"end_y":4,"duration":300})["swiped"],[1,2,3,4,300])
  self.assertEqual(self.tools.dispatch("portal.stop_app",{"app_id":"com.example"})["stopped"],"com.example")
  with self.assertRaises(Rejected):self.tools.dispatch("portal.tap",{"x":-1,"y":20})
  with self.assertRaises(Rejected):self.tools.dispatch("portal.stop_app",{"app_id":"com.other"})
 def test_allowlist(self):
  with self.assertRaises(Rejected):self.tools.dispatch("shell",{"cmd":"ls"})
  with self.assertRaises(Rejected):self.tools.dispatch("jadx.decompile",{"file":"a.apk"})
  with self.assertRaises(Rejected):self.tools.dispatch("recording.inspect",{"file":"../a.jsonl"})
 def test_import(self):
  r=self.stage/"a.jsonl"
  r.write_text(json.dumps({"schema_version":3,"i":1,"action":"start_app","args":{"app_id":"com.example"}})+"\n"+json.dumps({"schema_version":3,"i":2,"action":"wait","args":{"seconds":1}}))
  p=self.tools.dispatch("recording.inspect",{"file":r.name})
  self.assertEqual(p["steps"],[{"op":"launch","value":"com.example"},{"op":"pause","value":"1000"}])
  assert "system.capabilities" in self.tools.dispatch("system.capabilities",{})
 def test_reject_bad_record(self):
  r=self.stage/"bad.jsonl";r.write_text(json.dumps({"schema_version":3,"i":1,"action":"type","args":{"text":"secret"}}))
  with self.assertRaises(Rejected):self.tools.dispatch("recording.inspect",{"file":r.name})
 def test_python(self):
  (self.stage/"tasks.json").write_text(json.dumps({"goal":"Review work","steps":[{"op":"pause","value":"1000"}]}))
  result=self.tools.dispatch("python.run",{"file":"tasks.json","command":"plan"})
  self.assertEqual(result["exit_code"],0)
  plan=json.loads(result["output"])
  self.assertEqual(plan["goal"],"Review work")
  self.assertEqual(plan["steps"][-1]["op"],"report")
  (self.stage/"log.json").write_text(json.dumps([{"status":"done","duration_ms":1500},{"status":"active"}]))
  result=self.tools.dispatch("python.run",{"file":"log.json","command":"report"})
  self.assertEqual(result["exit_code"],0)
  report=json.loads(result["output"])
  self.assertEqual(report["status_counts"],{"done":1,"active":1})
  self.assertEqual(report["total_duration_ms"],1500)
  (self.stage/"data.json").write_text(json.dumps({"items":[{"status":"done","score":2,"note":"hello"},{"status":"active","score":4}]}))
  result=self.tools.dispatch("python.run",{"file":"data.json","command":"analyze"})
  self.assertEqual(result["exit_code"],0)
  analysis=json.loads(result["output"])
  self.assertEqual(analysis["records"],2)
  self.assertEqual(analysis["numeric_count"],2)
  self.assertEqual(analysis["numeric_sum"],6)
  self.assertEqual(analysis["numeric_average"],3)
  self.assertEqual(analysis["status_counts"],{"done":1,"active":1})
  self.assertNotIn("hello",result["output"])
  with self.assertRaises(Rejected):self.tools.dispatch("python.run",{"file":"../tasks.json","command":"plan"})
  with self.assertRaises(Rejected):self.tools.dispatch("python.run",{"file":"tasks.json","command":"shell"})
if __name__=="__main__":unittest.main()
