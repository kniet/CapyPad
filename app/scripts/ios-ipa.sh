#!/usr/bin/env bash
# Checks the built app and packs it into an unsigned IPA. Runs on macOS, in `.github/workflows/ios.yml`.
# Usage: ios-ipa.sh <App.app> <output folder>
set -euo pipefail

bundle=$1
output=$2
scripts=$(cd "$(dirname "$0")" && pwd)
version=$(node "$scripts/version.mjs" name)

expect() {
  local found
  found=$(plutil -extract "$1" raw -o - "$bundle/Info.plist")
  if [[ "$found" != "$2" ]]; then
    echo "$1 is '$found', not '$2'" >&2
    exit 1
  fi
}
expect CFBundleShortVersionString "$version"
expect CFBundleVersion "$(node "$scripts/version.mjs" code)"
# The bundle ID the certificate is for.
expect CFBundleIdentifier net.sunrise600.moonstone8027
node "$scripts/check-web.mjs" "$bundle/public" "$bundle/capacitor.config.json"

mkdir -p "$output/Payload"
ditto "$bundle" "$output/Payload/$(basename "$bundle")"
(cd "$output" && zip -qry "capypad-$version-unsigned.ipa" Payload)
