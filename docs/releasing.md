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
