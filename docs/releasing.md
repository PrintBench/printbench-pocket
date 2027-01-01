# Releasing PrintBench Pocket

Pocket has its own version, build number and Git tags. No server checkout,
matching server release or server credentials are needed.

## Record changes as you go

For each user-visible change, add one short plain-text sentence to
[unreleased.json](../releases/unreleased.json) in the same PR. Use `shared`
only if the change ships on both platforms. Use `ios` or `android` for
platform-specific changes. Describe the benefit to users and omit internal
tasks, credentials and planned features. Reviewers should check the wording
against the feature and remove duplicates.

## Prepare one version for both apps

1. Create a branch such as `chore/release-1-1-0` from main. Review pending
   notes against changes since each platform's last distributed tag, for
   example `git log --oneline android-v1.0.0..HEAD -- android/app/src/main`.
   If a store skipped a version, include the missed changes in that store's
   submission. Confirm compatibility, scopes and limitations separately.
2. Choose a higher X.Y.Z version. Use a patch for fixes, minor for new
   features and major for breaking changes. With [Fastlane](fastlane.md)
   installed, run `bundle exec fastlane prepare_release version:1.1.0`
   once, substituting the chosen version. This increments the shared build
   number, updates Pocket, PocketLive and PocketShare in both configurations and Android,
   appends the notes to [history.json](../releases/history.json), clears the
   pending lists and runs both verification scripts with the expected tags.
   Each platform needs at least one shared or platform-specific note.
3. Review both text exports in `fastlane/output/` and complete the
   [device checks](testing.md). Fix issues on the branch. To correct notes,
   edit only the new history entry. Retry with
   `bundle exec fastlane release_check version:1.1.0` to preserve the build
   number. Commit both project files and both JSON files in the release PR.
   CI checks version and build agreement and protects earlier entries.
4. After approval, tag the same reviewed main commit with `v1.1.0` and
   `android-v1.1.0`. Push both tags together with
   `git push --atomic origin v1.1.0 android-v1.1.0`. Each workflow checks
   its tag, main ancestry, the other tag if present, and that no pending
   notes remain at that commit. Review both drafts before publication.

The 1.0.0 build 1 entry records the starting project settings only. It cannot
be tagged through this process and makes no claim about an App Store release.

## iOS and App Store

For device builds, provision the Pocket, PocketLive and PocketShare targets with the shared App Group `group.com.owlmedia.printbench.pocket`. The share extension uses `com.owlmedia.printbench.share`. Verify both extensions on a signed device before distribution.

**Draft Pocket release** builds both configurations and packages the tracked
source, unsigned Release simulator app, licence notices and SHA-256 checksums.
Only the draft job has repository write access. Check the downloads with
`shasum -a 256 -c SHA256SUMS` in a directory containing both ZIPs and the
checksum file. Publish only when approved for announcement.

For an App Store update, copy `whats-new.txt` from the `pocket-release`
Actions artifact (or `fastlane/output/ios-1.1.0.txt` locally) into What's New
for the matching version. Check the selected build, wording and translations
against the previous live version. The GitHub draft adds distribution details
that do not belong in the store text.

The simulator ZIP is for Xcode. Distribution to iPhones through TestFlight or
the App Store requires a separately signed device archive. This workflow does
not use Apple credentials or submit builds to Apple.

## Android APK

The Android workflow uses separate `android-vX.Y.Z` tags. The iOS workflow
continues to handle `v*`. Pull requests, pushes to main and manual runs
produce a debug APK and test reports without release secrets.

1. Configure the GitHub environment `android-release` with required reviewers
   and deployment tags limited to `android-v*`. Protect the tag namespace.
   Store the base64-encoded production keystore as `ANDROID_KEYSTORE_BASE64`
   and set `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
   `ANDROID_KEY_PASSWORD` as environment secrets. Keep an offline backup of
   the original key. Updates must use the same signing identity.
2. Use the shared preparation and tagging steps above. CI checks the
   commit ancestry, version, tests, lint and APK contents before signing.
   The signing job downloads the unsigned APK without checking out or
   running project code. The draft uses the shared and Android notes.
3. Before promising an in-place update, resolve the application ID change
   from `app.printbench.pocket` at `android-v1.0.0` to
   `com.owlmedia.printbench`. Android treats these as separate apps.
4. Review the draft, compare the certificate fingerprint with the previous
   release using `apksigner verify --print-certs PrintBench-Pocket.apk`,
   and run `shasum -a 256 -c SHA256SUMS`. Verify both a clean install and
   an update. Document server compatibility and limitations before approval
   to publish. GitHub supplies corresponding source at the tagged commit.

A locally built `app-release-unsigned.apk` cannot be installed until signed.
Never distribute a debug-signed APK as the production release.
