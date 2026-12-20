"""Build the standalone, transient browser edition from the same UI."""
from pathlib import Path
import sys
root=Path(__file__).parent
source=(root/'assets/index.html').read_text(encoding='utf8')
bridge=(root/'browser.js').read_text(encoding='utf8')
Path(sys.argv[1] if len(sys.argv)>1 else 'DeepSync-Preview.html').write_text(source.replace('<script>','<script>\n'+bridge+'\n</script><script>',1),encoding='utf8')
