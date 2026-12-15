# Releasing PrintBench Pocket

Pocket has its own version, build number and Git tags. No server checkout,
matching server release or server credentials are needed.

1. On a release branch update `MARKETING_VERSION` and increment
   `CURRENT_PROJECT_VERSION` in both configurations of Pocket and PocketLive.
   Use a numeric two- or three-part version, for example `1.0` or `1.0.1`.
2. Run `RELEASE_TAG=v1.0 ./ios/scripts/verify.sh` using the intended tag.
   Complete the [screen checks](testing.md) and record server compatibility,
   relevant token scopes and any limitations in the release notes.
3. After review and merge, tag the reviewed commit on main with the exact
   version prefixed by `v`. Push only that tag to the Pocket remote.
4. **Draft Pocket release** builds both configurations, verifies the tag and
   packages the tracked source, unsigned Release simulator app, licence notices
   and SHA-256 checksums. Only the draft job has repository write access.
5. Review the draft and check the downloads with `shasum -a 256 -c SHA256SUMS`
   in a directory containing both ZIPs and the checksum file. Publish only
   when the release is approved for announcement.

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
2. Set `versionName` and increment `versionCode` in
   `android/app/build.gradle.kts`. Check the intended version locally with
   `ANDROID_RELEASE_TAG=android-v1.0.0 ./android/verify.sh`. Replace the
   example tag with the version being released.
3. After review, merge and device checks, tag the reviewed commit on main.
   Push only that Android tag. CI checks the commit ancestry, version,
   tests, lint and APK contents before signing. The signing job downloads
   the unsigned APK without checking out or running project code.
4. Review the draft, compare the certificate fingerprint with the previous
   release using `apksigner verify --print-certs PrintBench-Pocket.apk`,
   and run `shasum -a 256 -c SHA256SUMS`. Verify both a clean install and
   an update. Document server compatibility and limitations before approval
   to publish. GitHub supplies corresponding source at the tagged commit.

A locally built `app-release-unsigned.apk` cannot be installed until signed.
Never distribute a debug-signed APK as the production release.
