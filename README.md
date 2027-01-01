<p align="center">
  <img src="ios/Pocket/Assets.xcassets/Mark.imageset/Mark.svg" width="112" alt="PrintBench Pocket logo">
</p>

<h1 align="center">PrintBench Pocket</h1>

<p align="center">
  Your PrintBench workshop on your phone.<br>
  Native iPhone and Android apps for your self-hosted 3D printing workspace.
</p>

<p align="center">
  <a href="https://github.com/PrintBench/printbench-pocket/releases"><img src="https://img.shields.io/github/v/release/PrintBench/printbench-pocket?label=version&amp;style=flat-square" alt="Latest Pocket release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0--only-blue?style=flat-square" alt="AGPL-3.0-only licence"></a>
  <img src="https://img.shields.io/badge/iOS-17%2B-111111?style=flat-square&amp;logo=apple&amp;logoColor=white" alt="iOS 17 or later">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android 8.0 or later">
</p>

<p align="center">
  <a href="https://discord.gg/6xwqYj4Rh"><img src="https://img.shields.io/badge/Join_the_PrintBench_Discord-5865F2?style=flat-square&amp;logo=discord&amp;logoColor=white" alt="Join the PrintBench Discord"></a>
</p>

<p align="center">
  <img src="docs/android/models.png" alt="The Pocket model library in the Android demo workshop" width="280">
</p>

Pocket connects to your self-hosted [PrintBench](https://github.com/PrintBench/printbench) instance through its v1 API. Browse the models you already have, manage print requests, check filament stock and follow prints from your phone. Debug builds include an offline demo workshop.

## Features

- **Check the workshop.** Open Pocket to see active print logs, overdue requests, upcoming maintenance and low-stock spools. Tap an item to inspect it or choose one of the five tabs. Return via the PrintBench mark → **Workshop dashboard**.
- **Browse your model library.** Search models, creators, collections and tags in one box, browse creators, tags and collections, look through model files and save favourites.
- **Organise and import models.** Update names and notes, manage collection membership or import links from MakerWorld and Thingiverse into a writable library.
- **Manage the print queue.** Create and update requests, link them to models, assign them to a printer and see what is overdue.
- **Keep track of filament.** Scan the barcode on a box to add new rolls, or a label on a spool to open it. Add filaments manually or from the catalogue, edit spool names, locations and notes, record measurements and inspect stock changes.
- **Log your prints.** Record photos, notes, ratings, settings and filament use for each print.
- **Check printers and send files.** See every printer you own with its make and model, view the status of the connected ones and send them compatible files with the required permissions.
- **Keep up with maintenance.** See how many tasks are due, read the steps, tools and supplies for each, and record them as done.
- **Follow work from your Lock Screen.** Track a queue request, print or printer with an iPhone Live Activity or an Android notification.

<p align="center">
  <img src="docs/android/welcome.png" alt="The Android connection welcome screen" width="225">
  <img src="docs/android/queue.png" alt="The Pocket print queue in the Android demo workshop" width="225">
  <img src="docs/ios/queue.png" alt="The Pocket print queue in the iPhone demo workshop" width="225">
</p>

## Quick start

- **Android 8.0 or later.** Download `PrintBench-Pocket.apk` from the latest Android entry in [GitHub Releases](https://github.com/PrintBench/printbench-pocket/releases) and install it.
- **iOS 17 or later.** Open `ios/PrintBench Pocket.xcodeproj` in Xcode, select the **Pocket** scheme and run on an iPhone simulator. For a physical iPhone, set the signing team for both targets. If you change the app bundle ID, keep the extension ID under it with the `.live` suffix.

### Connect to PrintBench

If you are in the Debug workshop, choose **Demo → Set up my server** first.

1. In PrintBench on desktop, create a personal API token in Account settings. Choose the access needed below. Your account role still applies.
2. Choose **Get started** and enter the HTTPS URL of your instance. Include any reverse proxy path. Pocket also accepts an address ending in `/api/v1`. Use a direct address with a trusted certificate. Authenticated API calls never follow redirects. Downloads use a separate signed link without your token. For local simulator development, HTTP works on loopback, for example `http://127.0.0.1:3000`.
3. Choose **Continue**, paste the token and select **Verify connection**. The token guide links to your server’s Account settings. Review the account name, optionally enable **App lock**, and check access for each tab before choosing **Open PrintBench** to save the connection.
4. Tap the PrintBench mark to check the connection, see scopes, stop tracking or disconnect. Pocket saves one connection using the device-only Keychain on iOS or encryption with an Android Keystore key on Android. Disconnect removes it from the phone. Revoke the token on desktop if needed.

### Choose an appearance

Tap the PrintBench mark to open **Connection**. Under **Appearance**, choose **Light** or **Dark** to use that mode whenever you open Pocket on this device. Choose **System** (the default) to follow the device setting.

### Lock Pocket on this device

Tap the PrintBench mark and turn on **App lock** in **Connection**. Confirm your identity to turn it on or off. Tap **Unlock** whenever you open Pocket or return from another app. Anyone who can authenticate with the device credentials can unlock Pocket.

- iOS uses Face ID, Touch ID or the device passcode.
- Android uses supported biometrics or the device screen lock. Android 8 uses the screen lock. Screenshots are blocked on Android while App lock is on.

App lock is off by default and stays on across disconnects. If you remove the device passcode or screen lock, set one up again to unlock Pocket. App lock protects access to the app on this device. Live Activities and print notifications remain visible and can still refresh. Stop tracking to hide those details.

### Token access

| Area          | Access                            | Available actions                                                                                                     |
| ------------- | --------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| Models        | `model:read`                      | Browse models by creator, tag or collection, search, view likes, files and details                                                              |
| Model changes | `model:write`, `like:write`       | Edit names and notes, add to or remove from collections, like or unlike                                                              |
| Move          | `model:write`, `library:read`     | Move files to another writable library                                                                                |
| Import / upload | `model:upload`, `library:read`    | Import a model page or upload a file into a writable library                                                                           |
| Delete        | `model:delete`                    | Remove a model from the library and keep its files                                                                    |
| Queue         | `queue:read`, `queue:write`       | View, add, edit and delete requests, change status or printer                                                             |
| Filaments     | `filament:read`, `filament:write` | Scan a barcode or label, add manually or from the catalogue, edit or archive, edit spools and inspect stock changes  |
| Prints        | `print:read`, `print:write`       | View totals, filter history, log a print from a model, edit details and attach photos           |
| Printers      | `printer:read`, `printer:send`    | List printers, check status and send compatible files from a model                                                    |
| Maintenance   | `printer:read`, `print:write`     | See what upkeep each printer is due and how to do it, record a task as done, undo a record                            |

Read scopes alone enable browsing. The printer status endpoint also requires `printer:send`. This grants permission to send jobs. Leave it off for a read-only token. Uploading defaults to keeping the printer stopped. Starting a print requires turning on **Start after upload** and confirming the destination.

Instance administration, printer setup, user management, logs and diagnostics remain on desktop.

Printers added in PrintBench without a connection are listed with their make and model. They have no status and are not offered when sending a file. Older servers send no make or model, so Pocket leaves them out.

### Workshop dashboard

The dashboard shows sections permitted by your token. Use the refresh arrow to reload them. Active prints are logs marked in progress. A printer reporting live activity without a log is still visible in **Printers**. The dashboard shows up to three active prints and three overdue requests, with links to the full lists. Low stock uses each spool’s own threshold. Larger inventories can take longer because the server returns spool balances per filament.

### Home Screen and offline browsing

Long-press Pocket for **New request**, **Add filament**, **Import model** or **Search or log print**. To log a print, select a search result and choose **Log print**. Each action opens a screen for review. Your launcher may limit the number of shortcuts it shows.

Add the **Workshop** widget to see open requests, low-stock spools, maintenance due and tracked status. Visit Workshop to refresh the counts. Tracking follows the same refresh schedule as the Live Activity or Android notification. The widget has no token and cannot contact your server. App lock clears and hides the widget data. Live Activities and notifications have separate controls.

Turn on **Connection → Save offline** to keep up to 20 recent model details and thumbnails, plus queue and filament summaries on this device. Open a model after enabling the option to save it. Use **Browse saved data** in Connection or on the retry screen when a saved server is unreachable. These copies are read-only and may be stale. **Refresh saved data** updates queue and stock. Turning off the option, forgetting the connection or disconnecting removes the copies. Files explicitly exported to another app remain there.

### Review print history

Open **Prints** for the workshop or **Print history** in a model’s Details for that model alone. Select a result to list in-progress, successful, partial or failed prints. Choose **All prints** to see totals across all pages, including time and filament use. The success rate counts only successful and failed prints. It stays hidden until there is at least one of those outcomes. If the server cannot return totals, the list still works.

In **Printers**, select a printer and open **Print history** to see prints linked to its ID. This includes reference printers. A name alone does not establish a match. Printer history requires both read scopes and a server supporting the printer filter. Overall totals are hidden in this view.

### Print again

Open a saved print and scroll to **Print again**. **Queue again** prepares a new request with the model and material, and selects the previous printer if available in the queue choices. **Log another print** copies the saved model, printer, file and print settings. It starts with a fresh result, timing, notes, rating and spool usage. Review the draft and choose **Add to queue** or **Save print**. Neither action sends a job. Each option requires its corresponding write scope.

### Manage a spool

Open **Filaments**, choose the material and spool, then select **Edit spool** to set its purchase cost, empty weight and low-stock threshold in grams. Enter the net weight of filament when recording a measurement. Changing empty weight does not adjust stock. **Print usage** lists the model, date, outcome and grams for each run. In-progress amounts are estimates. **Archive spool** requires confirmation, removes the spool from stock and pickers and keeps historical usage.

### Record a print

Open a model and choose **Log print**, or select an existing record in **Prints**. Choose the file, record the outcome and add notes and a rating. Leave duration blank to calculate it from the start and finish times. Expand **Filament details** and **Slicer settings** for temperatures, supports, infill and other settings. Choose **Save print** to keep your edits.

Selecting model files needs `model:read`. With `filament:read`, use **Add spool** for each spool and enter its weight in grams. In-progress amounts are estimates. Finishing a print deducts the recorded amounts, including for failed prints. Removing a saved spool and saving returns its recorded usage to stock.

Open a saved record in **Prints → Print photos** to see pictures attached to that print. Tap **Choose photo**, review the image and select **Upload to this print**. Uploads save immediately, independently of your other edits. Pocket uses your existing API token with `print:read` for viewing and `print:write` for uploading. Older servers need an update to support print photos. In Demo, photos stay in memory for the session.

## Documentation

| Guide | What it covers |
| --- | --- |
| [Connect to PrintBench](#connect-to-printbench) | Server address, personal API tokens and permission scopes |
| [Models, queue and filament](#models-queue-and-filament) | Working with libraries, requests and spools |
| [Live Activities](#live-activities) | iPhone Live Activities, Android tracking notifications and refresh behaviour |
| [API coverage](docs/api-coverage.md) | Workshop tasks, API endpoints and desktop features |
| [Project guide](CLAUDE.md) | iOS and Android source layout and development conventions |
| [Testing](docs/testing.md) | Build, UI and manual device checks |
| [Fastlane](docs/fastlane.md) | Offline smoke checks, screenshots and release automation |
| [Releasing](docs/releasing.md) | Versioning, Android APKs and iOS simulator archives |
| [PrintBench documentation](https://docs.printbench.app) | Server deployment, administration and REST API |

### Models, queue and filament

- Type into the Models search box for quick matches across models, creators, tags and collections. Choose **Search all models** for the complete model results. Pocket falls back to full model search if quick search is unavailable.
- Open **Collections** from Models to browse the collections you can access. Choose **Creators** or **Tags** there to browse models by either one. You can also open a model and tap a creator or collection in Details. Use Back to return to your previous results.
- In Queue, choose Open or Closed and swipe left on a request, or open it and choose **Delete request**. Confirm to remove it permanently. Change its status to Cancelled instead to keep a record.
- With an up-to-date server, Queue shows how many requests are open, overdue, due soon and printing. Tap a count to see only those. Each request shows its reference, such as PB-001.
- Choose a model when adding or editing a request, or describe something that is not in your library yet and link it later. You can search by name and open the linked model from the saved request.
- Pick a printer to record where a request is being printed. This does not send a file or start the printer. Assigning a printer needs a member account.
- Mark a request Failed or Re-print to keep it open. Marking a linked request Printed or Failed also logs a print.
- Older servers have no references, counts, printers, Failed or Re-print, so Pocket leaves them out.
- In Filaments, swipe left or open the filament’s **…** menu and choose **Delete filament**. Confirming archives the filament and removes its spools from stock totals. Existing print history is preserved.
- Tap **+** in Models to import a MakerWorld or Thingiverse model page. Connect your account for that site in PrintBench's Account settings first. Printables only allows downloads in a browser, so download those files first. Choose a writable library and keep the sheet open to see the result. The server continues the import if you leave. The demo simulates a new model without fetching the URL.
- Share a MakerWorld or Thingiverse link to Pocket from another app. On iOS, confirm the handoff and open Pocket within 15 minutes. Only the latest pending link is offered. Review it and select a library before importing.
- To upload a local file or ZIP, choose **+ → Upload a file** in Models, select a file and library, and tap **Upload**. Keep Pocket open during transfer. **Check upload** shows indexing progress. Android temporarily copies the source, so allow enough free space.
- Open **Files** in model details to download an individual file or the complete ZIP. On iOS, choose **Save or share** after downloading. On Android, choose a save location and then share the saved file if needed. Real file transfers are unavailable in Demo.
- Long-press a model card or open the model to queue it, manage its collections, move it or delete it. In **Manage collections**, tap a plus to add the model or a tick to confirm removal from that collection alone. Deletion requires confirmation and keeps the files on disk. Subsequent scans skip that model.
- Moving requires a server that supports `POST /api/v1/models/{publicId}/move` and a running worker. Both libraries must be writable. Leave the path blank to preserve the existing folder. Older servers also omit creator and collection names from list responses. Open the model for full details.
- Tap **Add filament** in Filaments and choose **Enter manually** or **From catalogue**. Search the bundled data on your server by brand, product, material or colour. Select a colour and review the suggested fields before saving. Under **Stock**, set how many spools you have and how much is left on each, or choose 0 to add spools later. Open the saved filament’s **…** menu to edit its details.
- To add new rolls, tap **Scan** in Filaments and point the camera at the barcode on the box, or type the number under it. Check the details, set how many rolls you have and save. Then choose **Scan the next roll**.
  - If you have added that product before, Pocket copies the weights, cost and location from your last roll. Otherwise it uses your server’s catalogue.
  - Some brands print one barcode on several colours. Pocket asks which one you have.
  - Many products have no barcode in the catalogue. Choose the filament or enter it once, and your server recognises the barcode next time.
  - Scanning needs a server that supports `GET /api/v1/filament-lookup`. Pocket tells you if yours needs updating. Pictures are read on your phone and are not saved or sent.
- To tell one roll from another, print labels from PrintBench on the web and stick one on each spool. **Scan** reads those too.
  - After adding rolls, choose **Put labels on them** and scan a blank label for each. You can also scan the label first, then the box.
  - For a spool you already have, scan a blank label and choose **Put it on a spool I have**. Its old label stops working.
  - Scanning a label in use opens its spool. Turn on **Weight includes the spool** to weigh it without taking the filament off, if its empty weight is recorded. **Move spool** suggests the last place you used.
  - When logging a print, choose **Add spool → Scan a label**.

### Maintenance

- The badge on Printers counts the tasks due across your printers. Open **Maintenance** at the top of that tab, or from a printer, to see them.
- Open a task for its steps, warnings, tools and supplies. **Record as done** starts its count again. **Undo last record** takes back your own record, or anyone's if you are an admin.
- PrintBench has schedules for Bambu Lab printers so far. Other printers are listed as having none.
- Your server works out what is due. If it says no prints were logged on a printer in the last 30 days, tasks counted in spools or print hours may be due sooner than shown.
- Maintenance needs a member account and a server that supports `GET /api/v1/maintenance`. Otherwise Pocket leaves it out.
- Marking a task as not needed and choosing a printer's model remain on desktop. Pocket sends no maintenance notifications.

### Live Activities

On iPhone, open an active queue request, an in-progress print or a printer and select **Start Live Activity**. One item can be pinned at a time. Its name and status appear on the Lock Screen and on supported iPhones in the Dynamic Island. Choose a name suitable for display on a locked phone.

Pocket checks every 20 seconds while active. Tap the refresh arrow on the Lock Screen or expanded island to request a reading when Pocket is in the background. This requires authentication and a reachable server. Readings become stale after 75 seconds. A completed request or print ends tracking on the next successful check. Printer tracking continues until stopped or ended by iOS.

Queue and print statuses reflect PrintBench records. Printer probes report reachability and optionally a host state. Some printers only report connectivity. The current API provides no job percentage or ETA. Automatic updates during suspension would require a Live Activity push service and APNs credentials.

On Android, choose **Start tracking** on an open request, active print or printer and grant notification permission. Pocket refreshes the notification every 20 seconds while open. Use **Refresh** on the notification for a background reading. Lock-screen visibility follows Android settings. Only the recorded status or printer state is shown.

## Getting help

See [SUPPORT.md](SUPPORT.md) for connection troubleshooting and what to include when reporting a bug. Report vulnerabilities privately through [SECURITY.md](SECURITY.md).

## Contributing

Bug reports and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for local setup and the repository workflow.

Pocket builds independently of the PrintBench server. The [iOS app](ios/) uses SwiftUI, ActivityKit and WidgetKit. The [Android app](android/) uses Kotlin and Jetpack Compose. Pocket has its own versions, build numbers and release tags. Android, Pocket and PocketLive share one version and build number. Use the [release checklist](docs/releasing.md) to update them together.

### Run the demo in Xcode

Run the **Pocket** scheme with the Debug configuration. Pocket opens a local demo workshop, even when a real connection is saved. The **Demo** badge identifies this session. Search and like models, change the queue, measure spools, log prints and try Live Activities. Sending a file only changes simulated printer state. Demo changes last until the app process exits.

Tap **Demo → Set up my server** to leave the workshop. To bypass the demo on launch, add `-PocketSetup` under **Edit Scheme → Run → Arguments Passed On Launch**. Both paths restore a saved connection if one exists. To see first-run setup again, disconnect from the real server in the connection sheet first. Disconnecting clears the local token.

Release builds exclude the simulator data and sample gallery. They always use the [connection flow](#connect-to-printbench).

### Run on Android

Open `android/` in Android Studio or use JDK 17, Android SDK platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK directory. From the repository root run the following commands.

```sh
cd android
./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` to explore the offline demo. It uses a separate application ID so it can coexist with Release. Tap **Demo → Set up my server** for real setup. Follow the [connection guide](#connect-to-printbench) to use your own workshop. Android encrypts the connection with an Android Keystore key. Use the PrintBench mark to disconnect.

Run [Android checks](docs/testing.md#android) without an emulator. GitHub Actions provides the debug APK and screen captures. The [Android release process](docs/releasing.md#android-apk) signs the production APK and creates a draft on GitHub.

### Development automation

With Ruby 3.3+ and Bundler 4, run `bundle install` and `bundle exec fastlane lanes`.
Use `bundle exec fastlane verify` for both builds or `bundle exec fastlane smoke`
for offline UI checks and screenshots. See the [fastlane guide](docs/fastlane.md)
for individual platforms, visual comparisons and local release preparation.
The existing platform scripts still work without Ruby.
[**Pocket UI**](docs/fastlane.md#github-actions) checks PRs for visual changes.
Run it manually in GitHub Actions to download all 14 screenshots.

### Verification

Run the platform verification scripts from the repository root.

```sh
./ios/scripts/verify.sh
./android/verify.sh
```

The iOS script builds Debug and Release for the simulator and checks the embedded extension. The Android script checks both APK variants, runs Robolectric tests and runs lint. See the [testing guide](docs/testing.md) for requirements and manual device scenarios.

## License

PrintBench Pocket is licensed under the [GNU Affero General Public License
version 3 only](LICENSE) (`AGPL-3.0-only`), © 2026 Owl Media.

The original [MIT notice](LICENSES/MIT.txt) is retained for code previously
distributed under MIT. The change applies to Pocket independently of the
PrintBench server’s release history.
