#!/usr/bin/env python3
from pathlib import Path
from datetime import datetime
import re

path = Path('/srv/arch-releases/public/index.html')
command = "curl -fsSL https://hljrsa.cn:50113/releases/ota/arch-openwebrx/install.sh | sudo bash"
text = path.read_text(encoding='utf-8')
entry = "  'arch-openwebrx':'%s',\n" % command
if "'arch-openwebrx'" in text:
    text, count = re.subn(
        r"(?m)^\s*'arch-openwebrx'\s*:\s*'.*?',\s*$",
        entry.rstrip('\n'),
        text,
        count=1,
    )
    if count != 1:
        raise SystemExit('arch-openwebrx entry exists but could not be replaced')
    action = 'updated'
else:
    marker = 'const installCommands={\n'
    if marker not in text:
        raise SystemExit('installCommands marker not found')
    text = text.replace(marker, marker + entry, 1)
    action = 'inserted'

path.with_name(path.name + '.bak-' + datetime.now().strftime('%Y%m%d-%H%M%S') + '-arch-openwebrx').write_bytes(path.read_bytes())
path.write_text(text, encoding='utf-8')
if text.count("'arch-openwebrx'") != 1:
    raise SystemExit('arch-openwebrx entry count is not 1')
print(f"{action}: {command}")