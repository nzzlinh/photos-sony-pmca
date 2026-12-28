#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
preview_dir="$PWD/.tools/ui-preview"
mkdir -p "$preview_dir"
cp -R app/src/main/assets/ui/. "$preview_dir/"
cp tests/ui-browser.test.js "$preview_dir/fixture.js"
python3 - "$preview_dir/index.html" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
p.write_text(p.read_text().replace('</body>', '<script src="thumbnail.js"></script><script src="fixture.js"></script></body>'))
PY
# Install the local test tool with:
# npm install --prefix .tools/ui-browser --no-audit --no-fund playwright@1.48.2
node tests/render-ui.js
