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
class CompanionTests(unittest.TestCase):
 def setUp(self):
  self.temp=tempfile.TemporaryDirectory(dir=os.environ.get("TMPDIR"))
  self.stage=Path(self.temp.name)
  self.tools=Tools(self.stage,["portal.ping","portal.apps","portal.launch","recording.inspect"],["com.example"],portal_factory=Portal)
 def tearDown(self):self.temp.cleanup()
 def test_portal(self):
  self.assertTrue(self.tools.dispatch("portal.ping",{})["alive"])
  self.assertEqual(self.tools.dispatch("portal.apps",{})[0]["package"],"com.example")
  self.assertEqual(self.tools.dispatch("portal.launch",{"app_id":"com.example"})["launched"],"com.example")
  with self.assertRaises(Rejected):self.tools.dispatch("portal.launch",{"app_id":"com.other"})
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
if __name__=="__main__":unittest.main()
