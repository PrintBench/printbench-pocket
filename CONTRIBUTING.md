# Contributing to PrintBench Pocket

Start with the [project map](CLAUDE.md) and the [Code of Conduct](CODE_OF_CONDUCT.md).
Use [Support](SUPPORT.md) for questions and [Security](SECURITY.md) for private reports.

## Run locally

1. Install Xcode with an iOS Simulator runtime on macOS. Select the full Xcode
   installation for command-line builds and complete its first-launch setup.
2. Open `ios/PrintBench Pocket.xcodeproj`, choose **Pocket** and select an iPhone
   simulator. Run Debug to explore the demo without a server or Apple signing team.
3. For API work, follow the [connection guide](README.md#connect-to-printbench)
   with a disposable instance and a minimally scoped personal token. Keep local
   signing changes out of the project file.

## Submit a change

Branch from current `main`. Use `<type>/<slug>` with at most 60 characters
in total. Types are `feat`, `fix`, `chore`, `docs`, `refactor`, `test`, `ci`,
`perf` and `build`. Use lowercase letters, numbers and single hyphens in the
slug, for example `fix/empty-collection-picker`.

Keep each pull request focused on one problem. Explain why in the commit and
describe the user-visible result. Include sanitised screenshots for visual
changes and note any new API requirements or older-server behaviour. Update
the README when setup, permissions or supported actions change.

For user-visible changes, add a sentence to [pending release notes](releases/unreleased.json)
under `shared`, `ios` or `android`. Leave version bumps to the
[shared release process](docs/releasing.md).

Follow the [testing guide](docs/testing.md). Run `./ios/scripts/verify.sh` before
submitting and list which scenarios you exercised. CI builds both configurations
and checks the embedded extension. Manual device checks still matter for Live
Activities. Mark any checks you could not run.

## Licensing of contributions

PrintBench Pocket uses the [GNU Affero General Public License version 3 only](LICENSE)
(`AGPL-3.0-only`). By submitting a pull request you agree to license your
contribution on those terms. Preserve existing notices when reusing code or artwork.
