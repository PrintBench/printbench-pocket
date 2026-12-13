# PrintBench Pocket

This guide applies to all contributors and coding agents. Pocket is a native
iPhone client for PrintBench API v1. It targets iOS 17 and later, uses SwiftUI
and has no external package dependencies. Work from this repository alone.

## Project map

| Location | Responsibility |
| --- | --- |
| `PrintBench Pocket.xcodeproj` | Shared Pocket scheme, target membership, build settings and extension embedding |
| `Pocket/App.swift`, `Pocket/Onboarding.swift` | App entry, navigation, connection setup and account access |
| `Pocket/API.swift` | API requests, data types and connection handling |
| `Pocket/Components.swift`, `Pocket/Assets.xcassets` | Shared visual language and artwork |
| `Pocket/Models.swift`, `Pocket/ModelActions.swift` | Browsing, model details, imports and file operations |
| `Pocket/Filaments.swift`, `Pocket/Catalogue.swift` | Stock, spools and catalogue selection |
| `Pocket/Queue.swift`, `Pocket/Prints.swift`, `Pocket/Printers.swift` | Requests, print history and printer actions |
| `Pocket/Tracking.swift`, `Shared/PrintActivity.swift`, `Live/Live.swift` | Activity lifecycle, shared state, Lock Screen and Dynamic Island |
| `Pocket/DemoWorkshop.swift`, `DemoArt/` | Debug-only fixture data and gallery |

## Development

Open `PrintBench Pocket.xcodeproj`, select **Pocket** and run on an iPhone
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
final checkpoint run `./scripts/verify.sh` once from the repository root.

See [testing](docs/testing.md), [releasing](docs/releasing.md) and
[security reporting](SECURITY.md). Never publish a release or change signing
credentials as a side effect of a code change.
