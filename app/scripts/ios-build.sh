#!/usr/bin/env bash
# Builds the iOS app without a signature, with the version of pom.xml, after `npx cap sync ios`. Runs on macOS, in
# `.github/workflows/ios.yml`.
set -euo pipefail

app=$(cd "$(dirname "$0")/.." && pwd)

xcodebuild build \
  -quiet \
  -project "$app/ios/App/App.xcodeproj" \
  -scheme App \
  -configuration Release \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  -derivedDataPath "$DERIVED" \
  -clonedSourcePackagesDirPath "$PACKAGES" \
  ARCHS=arm64 \
  CODE_SIGNING_ALLOWED=NO \
  MARKETING_VERSION="$(node "$app/scripts/version.mjs" name)" \
  CURRENT_PROJECT_VERSION="$(node "$app/scripts/version.mjs" code)"
