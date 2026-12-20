"""Host browser regression for DeepSync-safe feature review; no network or phone actions."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

root = Path(__file__).resolve().parents[1]
with sync_playwright() as pw:
    browser = pw.chromium.launch(
        executable_path=os.environ.get("CHROMIUM", "/usr/bin/chromium"),
        args=["--no-sandbox"],
    )
    page = browser.new_page(viewport={"width": 390, "height": 844}, locale="en-US")
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.add_init_script(
        """window.calls=[];window.actions=[];window.Device={
        load:()=>JSON.stringify({models:['fast','smart','','',''],caps:{0:{vision:true},1:{vision:false}}}),
        store:s=>{window.state=JSON.parse(s);return true},share:()=>'',enabled:()=>true,
        hasKey:i=>i===0||i===1,key:()=>true,route:()=>JSON.stringify([1,0]),
        stream:(...a)=>calls.push(a),cancel:()=>{},action:(...a)=>actions.push(a),
        gatewayConfig:()=>'{}',approvalAudit:()=>'[]'}"""
    )
    page.goto((root / "assets/index.html").as_uri())

    def click(name):
        page.get_by_role("button", name=name, exact=True).first.click(timeout=2000)

    click("Tools")
    click("Calendar event")
    page.fill("dialog textarea", "Dentist")
    page.fill('dialog input[type="datetime-local"]', "2030-01-02T10:30")
    click("Continue in other app")
    assert page.evaluate("actions.at(-1)[0]") == "event"
    assert page.evaluate("actions.at(-1)[1]") == "Dentist"
    assert page.evaluate("actions.at(-1)[2]") > 0

    page.fill("#q", "Compare these")
    click("Tools")
    click("Compare AI")
    click("Send now")
    assert page.evaluate("calls.length") == 1
    first = page.evaluate("calls[0][0]")
    page.evaluate(f"receive({first!r},'=First')")
    page.wait_for_timeout(500)
    assert page.evaluate("calls.length") == 2
    second = page.evaluate("calls[1][0]")
    page.evaluate(f"receive({second!r},'=Second')")

    click("Tools")
    click("Response workspace")
    assert page.locator("dialog [type=checkbox]").count() == 2
    page.locator("dialog [type=checkbox]").first.check()
    page.locator("dialog [type=checkbox]").last.check()
    page.locator("dialog textarea").first.fill("First edited")
    click("Combine selected replies")
    assert "First edited" in page.input_value("dialog textarea")
    assert "Second" in page.input_value("dialog textarea")
    click("Close")

    page.evaluate("receive('photo','')")
    page.fill("#q", "Image question")
    click("Send")
    click("Send now")
    choices = page.evaluate("JSON.parse(calls.at(-1)[1]).map(x=>x.id)")
    assert choices == [0]

    click("Tools")
    click("Activity report")
    assert "First edited" in page.input_value("dialog textarea")
    assert "Recent conversations" in page.input_value("dialog textarea")
    assert not errors, errors
    browser.close()
    print("Calendar, response workspace, vision filtering and unified report UI passed")
