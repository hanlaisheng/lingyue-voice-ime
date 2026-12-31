#!/bin/bash
# Binary assets (icons, native lib, models, screenshots) are stored as
# base64 (*.b64) because the publishing channel is text-only.
# Run once after cloning to restore them:
set -e
cd "$(dirname "$0")/.."
find . -name '*.b64' | while read -r f; do
  base64 -d "$f" > "${f%.b64}"
  echo "decoded ${f%.b64}"
done
