# Local development with fastlane

Run from the repository root with Ruby 3.3+ and Bundler 4. Use a current Ruby
installation instead of the macOS system Ruby. The lockfile pins the tools.
Install the [platform requirements](testing.md) for each platform you use.
iOS screenshots need Xcode 16+ with an installed iPhone simulator runtime.
Android uses Robolectric, JDK 17 and the Android SDK. Set `ANDROID_HOME` if
the SDK is outside the usual macOS location.

```sh
bundle config set --local path vendor/bundle
bundle install
bundle exec fastlane lanes
bundle exec ruby fastlane/check.rb
```

The last command tests version edits on temporary project copies and checks
that missing, resized and single-pixel changes are detected.

## Build and verify

```sh
bundle exec fastlane ios build
bundle exec fastlane android build
bundle exec fastlane verify
```

The first two commands run the corresponding verification script. The third
runs Android followed by iOS, stopping on failure. The build and release workflows still run the original scripts directly.

## Offline UI tests and screenshots

```sh
bundle exec fastlane smoke
bundle exec fastlane screenshots target:ios
bundle exec fastlane screenshots target:android
```

Smoke and screenshots run the same tests. Omit `target` for both. Review the
seven PNGs per platform under `fastlane/output/{ios,android}`. They cover
Models, model details, Queue, Filaments, Prints, Printers and welcome.
Android reruns ScreenTest even with a warm Gradle cache. iOS uses a new
temporary iPhone 17 simulator, runs the shared scheme's Debug UI tests and
exports named attachments from `fastlane/output/Workshop.xcresult`. The test
uses fixed demo dates and bypasses saved credentials on the welcome screen.
It checks navigation from Workshop, real tab taps and queue filtering, then
launches directly into each of the five tabs for capture. This keeps the
transition from Workshop out of the translucent Models search bar.
The simulator clock uses 10:41 to avoid a locale-dependent leading zero.
Its position can still vary between hosts. Keep the full status bar in the
comparison and use the hosted simulator captures for CI references.
The simulator is deleted on exit. No printer or server is required.

Set `POCKET_DEVICE` and `POCKET_RUNTIME` to select an installed combination.
Use `xcrun simctl list runtimes` to find runtime identifiers. For example,

```sh
POCKET_DEVICE='iPhone 17' POCKET_RUNTIME=com.apple.CoreSimulator.SimRuntime.iOS-26-4 bundle exec fastlane smoke target:ios
```

## Compare screenshots

After inspecting the last successful captures, save them locally. Then run
a fresh comparison after your next change.

```sh
bundle exec fastlane baseline
bundle exec fastlane visual
```

Both support `target:ios` or `target:android`. Baseline replaces the selected
local references in `fastlane/baselines`. Visual never updates them. Missing
images, changed dimensions or any changed pixels fail the comparison.
Magenta pixels in `fastlane/output/diffs` mark differences for same-size images.
Keep the same device, OS, appearance and toolchain when comparing. Generated
files and baselines are ignored by Git. New checkouts need their own review.
Continue the [manual checks](testing.md), including accessibility and Live Activities.

## GitHub Actions

**Pocket UI** runs on PR open, reopen and new commits when the PR changes
Android or iOS files, Fastlane code or references, the bundle files,
`.gitattributes` or the Pocket UI workflow itself. Both jobs run for these
changes because Android also uses iOS demo artwork. PRs limited to files such
as documentation, issue templates or Dependabot settings skip both jobs.
Each job runs `smoke` once and then `compare_references` against
the seven reviewed images in `fastlane/references/<platform>`. The comparison
uses the PR checkout, so reviewers should inspect changes to those PNGs.
Use reviewed captures from the corresponding GitHub runner for each platform.
Use the same iPhone model and runtime for iOS captures. Android artwork
can differ by one colour value on Linux and macOS.
Use `visual` with a local baseline for development on another host.
Local `baseline` never changes these files. A missing reference, changed size
or pixel difference fails the job. Download the `visual-review-<platform>`
artifact for expected and actual images plus any same-size diffs.

For all 14 screenshots, go to **Actions → Pocket UI → Run workflow**, choose
a branch and run it. Download `pocket-screenshots-ios` and
`pocket-screenshots-android` from the run summary. Each contains seven PNGs.
Manual runs execute the UI tests without comparing or updating references.
Artifacts expire after 14 days.

For intentional UI changes, inspect the PR artifacts, copy only the approved
actual PNGs into the corresponding reference directory and include the changes
in the PR. Investigate device, runtime or font changes before replacing images.
To reproduce one comparison locally after a fresh capture, run

```sh
bundle exec fastlane smoke target:ios
bundle exec fastlane compare_references target:ios
```

## Prepare a release locally

Follow the [shared release checklist](releasing.md). Choose one higher X.Y.Z
version for both platforms. Run the preparation command once on a branch.

```sh
bundle exec fastlane prepare_release version:1.1.0
```

Preparation edits both projects and archives the pending notes before running
the builds. Retry the checks without incrementing again using the first command
below, or check one platform with the corresponding lane.

```sh
bundle exec fastlane release_check version:1.1.0
bundle exec fastlane ios release_check version:1.1.0
bundle exec fastlane android release_check version:1.1.0
```

Each check exports platform text to `fastlane/output/<platform>-<version>.txt`.
These lanes never create tags, change signing credentials, upload builds or
publish releases.
