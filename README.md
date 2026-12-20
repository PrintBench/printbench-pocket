# PrintBench Pocket

[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue.svg)](LICENSE)

Native clients for PrintBench’s v1 API. The iPhone app uses SwiftUI, ActivityKit and WidgetKit on iOS 17 or later. The [Android app](android/) uses Kotlin and Jetpack Compose on Android 8.0 or later.

## Repository layout

- [ios/](ios/) contains the iPhone app, Live Activity extension, Xcode project, demo artwork and build scripts.
- [android/](android/) contains the Kotlin and Jetpack Compose app, Gradle wrapper, Robolectric tests and APK verification script.
- `docs/` and `.github/` hold project documentation and repository automation.

Run the commands below from the repository root.

## Development automation

With Ruby 3.3+ and Bundler 4, run `bundle install` and `bundle exec fastlane lanes`.
Use `bundle exec fastlane verify` for both builds or `bundle exec fastlane smoke`
for offline UI checks and screenshots. See the [fastlane guide](docs/fastlane.md)
for individual platforms, visual comparisons and local release preparation.
The existing platform scripts still work without Ruby.
[**Pocket UI**](docs/fastlane.md#github-actions) checks PRs for visual changes.
Run it manually in GitHub Actions to download all 14 screenshots.

## Release independence

Pocket builds from this repository alone. Its version, build number and release tags are independent of the PrintBench server. Keep the Pocket and PocketLive targets on the same app version and build number. Server compatibility depends on the v1 API and the token permissions listed below.

## Run on Android

Open `android/` in Android Studio or use JDK 17, Android SDK platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK directory. From the repository root run the following commands.

```sh
cd android
./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` to explore the offline demo. It uses a separate application ID so it can coexist with Release. Tap **Demo → Set up my server** for real setup. Follow steps 2–5 below with the same server and permissions. Android encrypts the connection with an Android Keystore key. Use the PrintBench mark to disconnect.

Choose **Start tracking** on an open request, active print or printer and grant notification permission. Pocket refreshes the notification every 20 seconds while open. Use **Refresh** on the notification for a background reading. Lock-screen visibility follows Android settings. Only the recorded status or printer state is shown.

Run [Android checks](docs/testing.md#android) without an emulator. GitHub Actions provides the debug APK and screen captures. The [Android release process](docs/releasing.md#android-apk) signs the production APK and creates a draft on GitHub.

## Run the demo in Xcode

Run the **Pocket** scheme with the Debug configuration. Pocket opens a local demo workshop, even when a real connection is saved. The **Demo** badge identifies this session. Search and like models, change the queue, measure spools, log prints and try Live Activities. Sending a file only changes simulated printer state. Demo changes last until the app process exits.

Tap **Demo → Set up my server** to leave the workshop. To bypass the demo on launch, add `-PocketSetup` under **Edit Scheme → Run → Arguments Passed On Launch**. Both paths restore a saved connection if one exists. To see first-run setup again, disconnect from the real server in the connection sheet first. Disconnecting clears the local token.

Release builds exclude the simulator data and sample gallery. They always use the connection flow below.

## Connect to PrintBench

1. Open `ios/PrintBench Pocket.xcodeproj` in Xcode, select the **Pocket** scheme and pick an iPhone simulator. For a physical iPhone, set the signing team for both targets. If you change the app bundle ID, keep the extension ID under it with the `.live` suffix.
2. In PrintBench on desktop, create a personal API token in Account settings. Choose the access needed below. Your account role still applies.
3. Choose **Get started** and enter the HTTPS URL of your instance. Include any reverse proxy path. Pocket also accepts an address ending in `/api/v1`. Use a direct address with a trusted certificate. Redirects are refused. For local simulator development, HTTP works on loopback, for example `http://127.0.0.1:3000`.
4. Choose **Continue**, paste the token and select **Verify connection**. The token guide links to your server’s Account settings. Review the account name and access for each tab before choosing **Open PrintBench** to save the connection.
5. Tap the PrintBench mark to check the connection, see scopes, stop tracking or disconnect. Pocket saves one connection using the device-only Keychain on iOS or encryption with an Android Keystore key on Android. Disconnect removes it from the phone. Revoke the token on desktop if needed.

| Area          | Access                            | Available actions                                                                                                     |
| ------------- | --------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| Models        | `model:read`                      | Browse thumbnails, search, view likes, files and details                                                              |
| Model changes | `model:write`, `like:write`       | Edit names and notes, add to collections, like or unlike                                                              |
| Move          | `model:write`, `library:read`     | Move files to another writable library                                                                                |
| URL imports   | `model:upload`, `library:read`    | Import a model page into a writable library                                                                           |
| Delete        | `model:delete`                    | Remove a model from the library and keep its files                                                                    |
| Queue         | `queue:read`, `queue:write`       | View, add, edit and delete requests, change status                                                                    |
| Filaments     | `filament:read`, `filament:write` | Add manually or from the catalogue, edit or archive, manage spools and inspect stock changes                          |
| Prints        | `print:read`, `print:write`       | View history, log a print from a model, edit results and notes. Select a spool when logging to deduct grams           |
| Printers      | `printer:read`, `printer:send`    | List printers, check status and send compatible files from a model                                                    |

Read scopes alone enable browsing. The printer status endpoint also requires `printer:send`. This grants permission to send jobs. Leave it off for a read-only token. Uploading defaults to keeping the printer stopped. Starting a print requires turning on **Start after upload** and confirming the destination.

Instance administration, printer setup, user management, logs and diagnostics remain on desktop.

## Models, queue and filament

- Open **Collections** from Models to browse the collections you can access. You can also open a model and tap a creator or collection in Details. Use Back to return to your previous results.
- In Queue, choose Open or Closed and swipe left on a request, or open it and choose **Delete request**. Confirm to remove it permanently. Change its status to Cancelled instead to keep a record.
- When adding a request from Queue, choose an optional model. You can search by name and open the linked model from the saved request.
- In Filaments, swipe left or open the filament’s **…** menu and choose **Delete filament**. Confirming archives the filament and removes its spools from stock totals. Existing print history is preserved.
- Tap **+** in Models to import a Printables, MakerWorld or Thingiverse model page. Connect MakerWorld or Thingiverse in Account settings first. Choose a writable library and keep the sheet open to see the result. The server continues the import if you leave. The demo simulates a new model without fetching the URL.
- Long-press a model card or open the model to queue it, add it to an existing collection, move it or delete it. Deletion requires confirmation and keeps the files on disk. Subsequent scans skip that model.
- Moving requires a server that supports `POST /api/v1/models/{publicId}/move` and a running worker. Both libraries must be writable. Leave the path blank to preserve the existing folder. Older servers also omit creator and collection names from list responses. Open the model for full details.
- Tap **Add filament** in Filaments and choose **Enter manually** or **From catalogue**. Search the bundled data on your server by brand, product, material or colour. Select a colour and review the suggested fields before saving. Add a spool from the saved filament to track stock. Open the saved filament’s **…** menu to edit its details.

## Live Activities

Open an active queue request, an in-progress print or a printer and select **Start Live Activity**. One item can be pinned at a time. Its name and status appear on the Lock Screen and on supported iPhones in the Dynamic Island. Choose a name suitable for display on a locked phone.

Pocket checks every 20 seconds while active. Tap the refresh arrow on the Lock Screen or expanded island to request a reading when Pocket is in the background. This requires authentication and a reachable server. Readings become stale after 75 seconds. A completed request or print ends tracking on the next successful check. Printer tracking continues until stopped or ended by iOS.

Queue and print statuses reflect PrintBench records. Printer probes report reachability and optionally a host state. Some printers only report connectivity. The current API provides no job percentage or ETA. Automatic updates during suspension would require a Live Activity push service and APNs credentials.

## Verification

Build both iOS targets from the repository root with a simulator installed.

```sh
xcodebuild -project 'ios/PrintBench Pocket.xcodeproj' -scheme Pocket \
  -destination 'generic/platform=iOS Simulator' build
```

For a grouped smoke check against disposable data, connect and reopen Pocket, open a model, add it to the queue and check the linked request. Pin it, go Home, expand the island, refresh and stop tracking. Check a spool measurement against its history. Log a print with grams against a spool and verify the resulting balance. Check a printer's reported state. Disconnect and verify Pocket returns to the connection form. No physical job is needed for these checks.

## Project resources

See [Contributing](CONTRIBUTING.md), [Testing](docs/testing.md) and
[Releasing](docs/releasing.md) for development and CI. For help, see
[Support](SUPPORT.md). Report vulnerabilities privately through [Security](SECURITY.md).

## License

PrintBench Pocket is licensed under the [GNU Affero General Public License
version 3 only](LICENSE) (`AGPL-3.0-only`), © 2026 Owl Media.

The original [MIT notice](LICENSES/MIT.txt) is retained for code previously
distributed under MIT. The change applies to Pocket independently of the
PrintBench server’s release history.
