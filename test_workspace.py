"""Run with python -B test_workspace.py. No phone is contacted."""
import asyncio
import json
from pathlib import Path
import tempfile
from unittest.mock import patch
import httpx
from workspace import portal, make_plan

def test():
    seen = []
    def respond(request):
        assert request.url.host == "127.0.0.1" and request.method == "GET"
        seen.append(request.url.path)
        if request.url.path == "/ping":
            assert "Authorization" not in request.headers
            return httpx.Response(200, json={"ok": True})
        assert request.url.path == "/packages"
        assert request.headers["Authorization"] == "Bearer local-test-token"
        return httpx.Response(200, json={"result": {"packages": [
            {"packageName": "example.calendar"}, {"packageName": "example.other"}]}})
    with tempfile.TemporaryDirectory() as tmp, patch.dict("os.environ", PORTAL_TOKEN="local-test-token"):
        out = Path(tmp) / "plan.txt"
        asyncio.run(portal(["example.calendar"], out, httpx.MockTransport(respond)))
        assert seen == ["/ping", "/packages"]
        data = out.read_text()
        assert "other" not in data and "token" not in data
        assert json.loads(data)["steps"] == [{"op": "launch", "value": "example.calendar"}]
    for choice in ([], ["unavailable.app"], ["example.calendar"] * 16):
        try:
            make_plan(["example.calendar"], choice)
        except ValueError:
            continue
        raise AssertionError("Invalid choice accepted")
    print("Portal adapter checks passed")

if __name__ == "__main__":
    test()
