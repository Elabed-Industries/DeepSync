import os,subprocess,sys
from pathlib import Path
source=Path("assets/index.html").read_text()
pre,body=source.split("<script>")
js,post=body.split("</script>")
js+="\nwindow.receive=receive;window.back=back;"
result=subprocess.run([os.getenv("ESBUILD","esbuild"),"--minify","--format=iife","--target=chrome75"],input=js.encode(),stdout=subprocess.PIPE,check=True)
Path(sys.argv[1]).write_text(pre+"<script>"+result.stdout.decode()+"</script>"+post)
