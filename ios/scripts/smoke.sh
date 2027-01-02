#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
output="$PWD/../fastlane/output"
mkdir -p "$output"
result="$output/Workshop.xcresult"
rm -rf "$result" "$output/attachments"

# Never install over a developer's app or touch their simulator settings.
device=$(xcrun simctl create PocketQA "${POCKET_DEVICE:-iPhone 17}" ${POCKET_RUNTIME:+"$POCKET_RUNTIME"})
trap 'xcrun simctl delete "$device"' EXIT
xcrun simctl boot "$device"
xcrun simctl bootstatus "$device"
xcrun simctl status_bar "$device" override --time 10:41
test_status=0
xcodebuild -quiet -project 'PrintBench Pocket.xcodeproj' -scheme Pocket \
  -configuration Debug -destination "platform=iOS Simulator,id=$device" \
  -derivedDataPath "${DERIVED_DATA_PATH:-$PWD/DerivedData}" \
  -parallel-testing-enabled NO -resultBundlePath "$result" test || test_status=$?
if (( test_status != 0 )); then
  if [[ -d "$result" ]]; then
    xcrun xcresulttool get test-results summary --path "$result" >&2 || true
  fi
  exit "$test_status"
fi
xcrun xcresulttool export attachments --path "$result" --output-path "$output/attachments"
