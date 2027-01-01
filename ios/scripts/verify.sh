#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."

derived="${DERIVED_DATA_PATH:-$PWD/DerivedData}"
for config in Debug Release; do
  xcodebuild -quiet -project 'PrintBench Pocket.xcodeproj' -scheme Pocket \
    -configuration "$config" -destination 'generic/platform=iOS Simulator' \
    -derivedDataPath "$derived" CODE_SIGNING_ALLOWED=NO build

  app="$derived/Build/Products/$config-iphonesimulator/Pocket.app"
  live="$app/PlugIns/PocketLive.appex"
  value() { plutil -extract "$2" raw -o - "$1/Info.plist" || exit 1; }
  for key in CFBundleShortVersionString CFBundleVersion; do
    version=$(value "$app" "$key")
    extension=$(value "$live" "$key")
    if [[ -z "$version" || "$version" != "$extension" ]]; then
      echo "$config: Pocket and PocketLive must match on $key" >&2
      exit 1
    fi
  done
  identifier=$(value "$app" CFBundleIdentifier)
  extension_id=$(value "$live" CFBundleIdentifier)
  if [[ "$extension_id" != "$identifier.live" ]]; then
    echo "$config: expected extension identifier $identifier.live" >&2
    exit 1
  fi
  share="$app/PlugIns/PocketShare.appex"
  for key in CFBundleShortVersionString CFBundleVersion; do
    [[ "$(value "$app" "$key")" == "$(value "$share" "$key")" ]] || exit 1
  done
  [[ "$(value "$share" CFBundleIdentifier)" == "$identifier.share" ]] || exit 1
  if [[ "$config" == Debug ]]; then
    if [[ ! -d "$app/DemoArt" ]]; then
      echo 'Debug is missing the demo gallery' >&2
      exit 1
    fi
  else
    if [[ -e "$app/DemoArt" ]]; then
      echo 'Release includes the demo gallery' >&2
      exit 1
    fi
    if [[ -n "${RELEASE_TAG:-}" ]]; then
      marketing=$(value "$app" CFBundleShortVersionString)
      if [[ "$RELEASE_TAG" != "v$marketing" || ! "$RELEASE_TAG" =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]]; then
        echo "Expected a numeric release tag matching v$marketing" >&2
        exit 1
      fi
    fi
  fi
  echo "$config verified with embedded PocketLive"
done
