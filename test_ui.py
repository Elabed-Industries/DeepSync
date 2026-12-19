"""Browser regression with a mock Android bridge. No API requests."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import os
with sync_playwright() as pw:
 browser=pw.chromium.launch(executable_path=os.environ.get('CHROMIUM','/usr/bin/chromium'),args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':360,'height':780},locale='en-US')
 errors=[]
 p.on('pageerror',lambda e:errors.append(str(e)))
 p.add_init_script("""window.Device={load:()=>localStorage.data||'{}',store:s=>{localStorage.data=s;return true},enabled:()=>true,hasKey:p=>!!localStorage["key"+p],key:(p,k)=>{if(k!=null)localStorage['key'+p]=k;return !!localStorage['key'+p]},share:()=>'',action:(...args)=>window.action=args,ask:(...args)=>(window.calls??=[]).push(args)}""")
 p.goto(Path(os.environ.get('TEST_PAGE',Path(__file__).parent/'assets/index.html')).resolve().as_uri())
 def click(s):p.get_by_role('button',name=s,exact=True).first.click(timeout=1600)
 def send(s,button='Send'):
  p.fill('#q',s);click(button)
 def fit():assert p.evaluate('document.body.scrollWidth<=innerWidth && document.querySelector("main").scrollWidth<=document.querySelector("main").clientWidth')
 fit()
 send('Remind me in 20 minutes to take a break')
 assert p.input_value('dialog textarea')=='take a break'
 click('Save');click('Complete');click('Reopen');click('Chat')
 send('note <img src=x onerror=alert()>');click('Save');assert p.locator('img').count()==0
 p.reload();click('Memory');assert '<img' in p.inner_text('main')
 click('Chat');send('task walk');click('Save');click('Plan my day');click('Apply times')
 assert p.evaluate("JSON.parse(localStorage.data).tasks.every(t=>t.at>0)")
 click('Chat');send('open YouTube');click('Continue in other app');assert p.evaluate('window.action[1]')=='YouTube'
 click('Settings');click('العربية');click('المساعد');fit()
 send('فكرني بعد ٢٠ دقيقة أشرب مياه','إرسال');assert p.input_value('dialog textarea')=='أشرب مياه';click('حفظ')
 click('الإعدادات');click('English')
 for i in ('1','0'):
  p.select_option('#provider-select',i);p.fill('[placeholder="Model ID"]','test-model');p.fill('[type=password]','fake');click('Save connection')
 click('Chat');send('Hello');assert not p.evaluate('window.calls');click('Close')
 click('Tools');click('Compare AI');click('Send now');assert p.evaluate('calls.length')==2
 p.evaluate("calls.forEach(c=>receive(c[4],'=Test <b>response</b>'))")
 assert p.inner_text('main').count('Test <b>response</b>')==2
 click('Tools');click('Combine replies');p.locator('dialog [type=checkbox]').first.check();p.locator('dialog [type=checkbox]').last.check();click('Review prompt')
 assert p.input_value('dialog textarea').count('Test <b>response</b>')==2
 assert p.evaluate('calls.length')==2
 click('Close')
 fit();click('More');click('Build checklist');p.check('dialog [type=checkbox]');click('Add selected tasks');click('Chat');click('New chat');click('Clear')
 assert p.evaluate('()=>{let S=JSON.parse(localStorage.data);return !S.chat.length && S.tasks.length===4 && S.notes.length===1}')
 click('Tools');click('Routines');click('New routine')
 p.fill('input[placeholder="Routine name"]','Daily review');p.fill('input[placeholder="Details"]','Read paper')
 click('Add step');p.locator('dialog select').last.select_option('notes')
 p.locator('input[placeholder="Details"]').last.fill('Find DOI')
 click('Save routine');click('Run');click('Add and continue');click('Pause')
 p.reload();click('Tools');click('Routines');click('Resume');click('Add and continue')
 assert p.evaluate('()=>{let s=JSON.parse(localStorage.data);return s.routines[0].pos===2 && s.tasks.length===5 && s.notes.length===2}')
 click('Close');click('Tools');click('Activity report');click('Save text file')
 assert p.evaluate("action[0]==='file'&&action[1].includes('Read paper')")
 click('Close');p.evaluate("receive('document','file data')");assert p.input_value('dialog textarea')=='file data'
 click('Close')
 click('Tools');click('Plan a goal')
 p.fill('dialog textarea','ابحث عن قطار\nمهمة احجز التذكرة')
 click('Parse offline');assert p.locator('dialog select').all_text_contents() and p.locator('dialog select').count()==2
 assert p.locator('dialog select').first.input_value()=='search'
 click('Close');click('Tools');click('Plan a goal');p.fill('dialog textarea','plan a trip');click('Plan with AI');click('Send now')
 p.evaluate("""receive(calls.at(-1)[4],'='+JSON.stringify({title:'Trip',steps:[{op:'map',value:'Cairo'}]}))""")
 click('Review plan');assert p.input_value('[placeholder="Routine name"]')=='Trip';click('Close')
 send('another');click('Send now')
 p.evaluate("""receive(calls.at(-1)[4],'='+JSON.stringify({title:'Invalid',steps:[{op:'unknown',value:'input'}]}))""")
 assert p.get_by_role('button',name='Review plan').count()==1
 assert p.evaluate("JSON.parse(localStorage.data).routines.length") == 1
 click('Tools');click('Import routine')
 p.fill('dialog textarea','open Calendar\nsay "Ready"\nwait 1500\nnote "Meet"')
 click('Review steps')
 assert p.locator('dialog select').evaluate_all('xs=>xs.map(x=>x.value)')==['launch','speak','pause','notes']
 click('Save routine');assert p.evaluate("JSON.parse(localStorage.data).routines.length")==2
 click('Close');click('Tools');click('Import routine')
 p.fill('dialog textarea','{"schema_version":3,"i":1,"action":"tap","args":{"x":10,"y":25}}')
 click('Review steps');assert p.input_value('dialog select')=='guide';click('Close')
 click('Tools');click('Import routine');p.fill('dialog textarea','{"schema_version":3,"i":1,"action":"type","args":{"text":"test"}}')
 click('Review steps');assert p.locator('dialog select').count()==0
 click('Close');click('Tools');click('Conversations')
 p.fill('[placeholder="Conversation title"]','Research')
 p.fill('dialog textarea','Concise')
 click('Create conversation');send('Hello');assert p.input_value('dialog textarea')=='Concise\n\nHello'
 click('Close');p.fill('#q','');click('Memory');assert 'Find DOI' not in p.inner_text('main')
 click('Chat');click('Tools');click('Conversations');click('Switch');click('Memory')
 assert 'Find DOI' in p.inner_text('main')
 assert not errors,errors
 print('UI regression passed')
 browser.close()
