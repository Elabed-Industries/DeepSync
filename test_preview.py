"""Exercise the standalone file, with no Android bridge or network."""
from playwright.sync_api import sync_playwright
from pathlib import Path
import os,sys
with sync_playwright() as pw:
 downloads=Path(os.environ.get('TMPDIR','.')).resolve()/'deepsync-preview-downloads'; downloads.mkdir(exist_ok=True)
 browser=pw.chromium.launch(executable_path=os.environ.get('CHROMIUM','/usr/bin/chromium'), downloads_path=str(downloads), args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':360,'height':780},locale='en-US',offline=True)
 errors=[]
 p.on('pageerror',lambda e:errors.append(str(e)))
 p.set_default_timeout(2500)
 p.add_init_script("""const original=URL.createObjectURL.bind(URL);URL.createObjectURL=b=>{b.text().then(t=>window.exportedBlob=t);return original(b)}""")
 p.goto(Path(sys.argv[1]).resolve().as_uri())
 def click(s):p.get_by_role('button',name=s,exact=True).first.click()
 click('Settings');click('العربية');click('المساعد')
 p.fill('#q','مهمة تجهيز المحاضرة');click('إرسال');click('حفظ')
 assert 'تجهيز المحاضرة' in p.inner_text('main')
 click('المساعد');click('الأدوات');click('تقرير النشاط')
 assert 'تجهيز المحاضرة' in p.input_value('dialog textarea')
 with p.expect_download() as event:click('احفظ ملف نصي')
 p.wait_for_timeout(300)
 assert 'تجهيز المحاضرة' in p.evaluate('window.exportedBlob')
 failure=event.value.failure()
 if failure:print('Preview export blob verified; browser download not verified: '+failure)
 else:assert 'تجهيز المحاضرة' in event.value.path().read_text()
 assert not errors,errors
 print('Standalone preview interaction and export content passed')
 browser.close()
