#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
preview_dir="$PWD/.tools/ui-preview"
mkdir -p "$preview_dir"
cp app/src/main/assets/ui/* "$preview_dir/"
cp tests/ui-browser.test.js "$preview_dir/fixture.js"
python3 - "$preview_dir/index.html" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
p.write_text(p.read_text().replace('</body>', '<script src="fixture.js"></script></body>'))
PY
browser_bin="${BROWSER:-/opt/brave.com/brave/brave}"
for screen in menu gallery settings connecting uploading compact-menu compact-gallery compact-settings compact-connecting compact-uploading camera-menu camera-gallery camera-settings camera-connecting camera-uploading; do
    viewport=854,480
    if [[ "$screen" == compact-* ]]; then viewport=424,240; fi
    if [[ "$screen" == camera-* ]]; then viewport=640,480; fi
    timeout 30 "$browser_bin" --headless --no-sandbox --disable-gpu --window-size="$viewport" \
        --hide-scrollbars --virtual-time-budget=1500 \
        --screenshot="$preview_dir/$screen.png" --dump-dom \
        "file://$preview_dir/index.html?$screen" > "$preview_dir/$screen-result.html" 2> "$preview_dir/$screen-browser.log"
done
python3 - "$preview_dir" <<'PY'
from pathlib import Path
import sys
for screen in ('menu', 'gallery', 'settings', 'connecting', 'uploading', 'compact-menu', 'compact-gallery', 'compact-settings', 'compact-connecting', 'compact-uploading', 'camera-menu', 'camera-gallery', 'camera-settings', 'camera-connecting', 'camera-uploading'):
    p = Path(sys.argv[1]) / (screen + '-result.html')
    assert '<meta name="test-result" content="PASS">' in p.read_text(), 'UI checks failed: ' + str(p)
print('Browser workflow and full/compact viewport checks passed; screenshots in .tools/ui-preview/')
PY
