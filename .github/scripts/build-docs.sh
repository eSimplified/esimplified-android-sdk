#!/usr/bin/env bash
set -euo pipefail

version="$1"
out="${2:-build/release-docs}"
name="esimplified-android-sdk-$version"

rm -rf "$out"
mkdir -p "$out"
root=$(pwd)

./gradlew dokkaGenerate
(cd build/dokka && zip -qr "$root/$out/$name-api-reference.zip" html)

python3 .github/scripts/markdown-to-html.py "eSimplified Android SDK $version" SDK_API_REFERENCE.md MIGRATION.md > "$out/reference.html"

chrome="${CHROME:-$(command -v google-chrome || command -v chromium || command -v chromium-browser || true)}"
if [ -z "$chrome" ]; then
  echo "::error::No Chrome or Chromium found to print the PDF"
  exit 1
fi
"$chrome" --headless --disable-gpu --no-sandbox --no-pdf-header-footer \
  --print-to-pdf="$root/$out/$name-reference.pdf" "file://$root/$out/reference.html"
rm "$out/reference.html"

test -s "$out/$name-reference.pdf"
test -s "$out/$name-api-reference.zip"
ls -l "$out"
