# PrintBench Pocket

This guide applies to all contributors and coding agents. Pocket has native
clients for PrintBench API v1 on iOS 17+ and Android 8.0+. Work from this
repository alone. Shared repository policies and workflows live at the root.

## Android project map

Open `android/` in Android Studio. The Kotlin and Jetpack Compose app lives in
`android/app/src/main/`. The offline workshop lives in `src/debug/` and shares
the iOS demo artwork. Release opens connection setup and excludes the workshop.
Keep the saved connection encrypted with an Android Keystore key.

Run `./android/verify.sh` from the repository root to check both APKs, run
Robolectric tests and lint both variants. See [Android checks](docs/testing.md#android)
for SDK requirements and device coverage.

## iOS project map

Keep iOS sources, resources and build scripts in `ios/`. The SwiftUI app has
no external package dependencies.

| Location | Responsibility |
| --- | --- |
| `ios/PrintBench Pocket.xcodeproj` | Shared Pocket scheme, target membership, build settings and extension embedding |
| `ios/Pocket/App.swift`, `ios/Pocket/Onboarding.swift` | App entry, navigation, connection setup and account access |
| `ios/Pocket/API.swift` | API requests, data types and connection handling |
| `ios/Pocket/Components.swift`, `ios/Pocket/Assets.xcassets` | Shared visual language and artwork |
| `ios/Pocket/Models.swift`, `ios/Pocket/ModelActions.swift` | Browsing, model details, imports and file operations |
| `ios/Pocket/Filaments.swift`, `ios/Pocket/Catalogue.swift` | Stock, spools and catalogue selection |
| `ios/Pocket/Queue.swift`, `ios/Pocket/Prints.swift`, `ios/Pocket/Printers.swift` | Requests, print history and printer actions |
| `ios/Pocket/PrintPhotos.swift` | Print photo thumbnails, grid, viewer, uploads and removal |
| `ios/Pocket/Maintenance.swift` | What each printer is due, how to do it and recording it |
| `ios/Pocket/Tracking.swift`, `ios/Shared/PrintActivity.swift`, `ios/Live/Live.swift` | Activity lifecycle, shared state, Lock Screen and Dynamic Island |
| `ios/Pocket/DemoWorkshop.swift`, `ios/DemoArt/` | Debug-only fixture data and gallery, with the maintenance both apps' demos show |

## Development

Open `ios/PrintBench Pocket.xcodeproj`, select **Pocket** and run on an iPhone
simulator. Debug starts in the demo workshop. Use the `-PocketSetup` launch
argument for the real connection flow. Release must exclude demo data.
Add new Swift files to the appropriate target in Xcode. Shared activity types
must compile in both the app and the extension.

- Follow the existing SwiftUI components and PrintBench colours. Check large
  text, VoiceOver labels and long model names on small screens.
- Keep token storage in the device-only Keychain. Preserve HTTPS and redirect
  checks. Never put tokens in activity state, fixtures, URLs or logs.
- Respect API capabilities and account permissions. Keep older server responses
  readable when adding optional fields. Preserve confirmation for destructive
  actions and explicit opt-in for starting a print.
- Keep instance configuration, user administration, diagnostics and logs on
  desktop. Pocket versions and tags are independent of server releases.

## Workflow

Use a short branch such as `feat/catalogue-search` or `fix/queue-refresh`.
Explain why the change is needed. Follow [CONTRIBUTING.md](CONTRIBUTING.md).
For work spanning screens, list the slices before editing. Finish a slice,
exercise its scenarios, fix failures and rerun only affected checks. At the
final checkpoint run `./ios/scripts/verify.sh` once from the repository root.

See [testing](docs/testing.md), [releasing](docs/releasing.md) and
[security reporting](SECURITY.md). Never publish a release or change signing
credentials as a side effect of a code change.

For offline UI changes use [fastlane](docs/fastlane.md) to run
`bundle exec fastlane smoke target:ios` or `target:android`. Compare with
`visual` when a reviewed baseline exists. Inspect differences before updating
baselines. Keep the full verification scripts and manual device checks.
