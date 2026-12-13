# PrintBench Pocket

A native iPhone client for PrintBench's v1 API. Requires iOS 17 or later.
The app uses SwiftUI, ActivityKit and WidgetKit with no third-party dependencies.

## Release independence

Pocket builds from this repository alone. Its version, build number and release tags are independent of the PrintBench server. Keep the Pocket and PocketLive targets on the same app version and build number. Server compatibility depends on the v1 API and the token permissions listed below.

## Run the app

1. Open `PrintBench Pocket.xcodeproj` in Xcode, select the **Pocket** scheme and pick an iPhone simulator. For a physical iPhone, set the signing team for both targets. If you change the app bundle ID, keep the extension ID under it with the `.live` suffix.
2. In PrintBench on desktop, create a personal API token in Account settings. Choose the access needed below. Your account role still applies.
3. Run Pocket and enter the HTTPS URL of your instance and the token. Include any reverse proxy path. Pocket also accepts an address ending in `/api/v1`. Use a direct address with a trusted certificate. Redirects are refused. For local simulator development, HTTP works on loopback, for example `http://127.0.0.1:3000`.
4. Tap the PrintBench mark to check the connection, see scopes, stop an activity or disconnect. Pocket stores one connection in the device-only Keychain. Disconnect removes it from the phone. Revoke the token on desktop if needed.

| Area          | Access                            | Available actions                                                                                           |
| ------------- | --------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| Models        | `model:read`                      | Browse thumbnails, search, view likes, files and details                                                    |
| Model changes | `model:write`, `like:write`       | Edit names and notes, like or unlike                                                                        |
| Queue         | `queue:read`, `queue:write`       | View open and closed requests, add and edit requests, change status                                         |
| Filaments     | `filament:read`, `filament:write` | View and edit filaments, add spools, record net weight and inspect stock changes                            |
| Prints        | `print:read`, `print:write`       | View history, log a print from a model, edit results and notes. Select a spool when logging to deduct grams |
| Printers      | `printer:read`, `printer:send`    | List printers, check status and send compatible files from a model                                          |

Read scopes alone enable browsing. The printer status endpoint also requires `printer:send`. This grants permission to send jobs. Leave it off for a read-only token. Uploading defaults to keeping the printer stopped. Starting a print requires turning on **Start after upload** and confirming the destination.

Instance administration, printer setup, user management, logs and diagnostics remain on desktop.

## Live Activities

Open an active queue request, an in-progress print or a printer and select **Start Live Activity**. One item can be pinned at a time. Its name and status appear on the Lock Screen and on supported iPhones in the Dynamic Island. Choose a name suitable for display on a locked phone.

Pocket checks every 20 seconds while active. Tap the refresh arrow on the Lock Screen or expanded island to request a reading when Pocket is in the background. This requires authentication and a reachable server. Readings become stale after 75 seconds. A completed request or print ends tracking on the next successful check. Printer tracking continues until stopped or ended by iOS.

Queue and print statuses reflect PrintBench records. Printer probes report reachability and optionally a host state. Some printers only report connectivity. The current API provides no job percentage or ETA. Automatic updates during suspension would require a Live Activity push service and APNs credentials.

## Verification

Build both targets from this directory with a simulator installed.

```sh
xcodebuild -project 'PrintBench Pocket.xcodeproj' -scheme Pocket \
  -destination 'generic/platform=iOS Simulator' build
```

For a grouped smoke check against disposable data, connect and reopen Pocket, open a model, add it to the queue and check the linked request. Pin it, go Home, expand the island, refresh and stop tracking. Check a spool measurement against its history. Log a print with grams against a spool and verify the resulting balance. Check a printer's reported state. Disconnect and verify Pocket returns to the connection form. No physical job is needed for these checks.
