#!/usr/bin/env bash
# Downloads the pinned official web builds of the four Craft engines into app/src/main/assets/web/<engine>/.
set -euo pipefail
DEST="${1:-app/src/main/assets/web}"
grep -v '^#' ci/craft-sources.txt | while read -r app ver; do
  [ -n "$app" ] || continue
  url="https://github.com/storytold/$app/releases/download/v$ver/$app-web-$ver.zip"
  echo "== $app $ver"
  curl -fsSL --retry 3 -o "/tmp/$app.zip" "$url"
  rm -rf "$DEST/$app" "/tmp/$app-x"
  mkdir -p "$DEST/$app" "/tmp/$app-x"
  unzip -q "/tmp/$app.zip" -d "/tmp/$app-x"
  inner=$(find "/tmp/$app-x" -maxdepth 1 -mindepth 1 -type d | head -n 1)
  cp -r "$inner"/. "$DEST/$app/"
  test -f "$DEST/$app/index.html"
  du -sh "$DEST/$app"
done
