# Checking PrintBench Pocket

Plan work in complete screens or feature slices. Exercise the affected rows
below after each slice. Fix failures and repeat the affected checks. Before
handoff run `./ios/scripts/verify.sh` once for the full build. Record any missing
device or server coverage in the pull request.

## Build contract

The script builds Debug and Release with the shared Pocket scheme for the
generic iOS Simulator. It checks the embedded extension’s identifier, version
and build number, and checks that the demo gallery ships only in Debug.
It writes to `ios/DerivedData/` by default. Set `DERIVED_DATA_PATH` to use an
isolated build directory. No signing credentials or server are required.

The shared scheme includes PocketUITests. Run the [fastlane smoke lane](fastlane.md)
to check demo navigation, model details, queue filtering and clean setup. The
build script alone does not run UI tests. For new checks, name the user action or contract at risk, reproduce
the failure when possible and explain how the check catches it. Never remove
or weaken a check to make CI pass.

## Screen checks

Use the Debug workshop for repeatable changes. For real API checks use a
disposable instance with synthetic data and limited tokens.

| Area | Scenario and expected result |
| --- | --- |
| Connection | Launch Debug and confirm Demo. Use `-PocketSetup` with no saved connection. Reject a bad token, verify a valid one, reopen, then disconnect and confirm setup returns. |
| App lock | After verifying a token, check both enabling App lock and continuing without it. Confirm the choice in Connection. In Connection, cancel enabling App lock, then enable it. Background with an editor or sheet open and check the app switcher hides it. Return, cancel authentication and verify Back cannot reveal content. Retry with biometrics and device credentials. Relaunch, check setup and saved accounts stay behind the lock, and test a photo picker round trip. Cancel disabling, then disable and relaunch. Check an unenrolled device, Android 8 screen lock, rotation and notification entry. |
| Access | Use a read-only token. Confirm unavailable writes cannot change data. Check error recovery with the server offline. |
| Models | Search and inspect a model with several collections. Verify the card shows creator and collection names as plain text and opens the model. Open the creator and each collection from Details. Check that only matching models appear and Back restores the previous view. Queue it and open the request. Test import, move and deletion only with disposable data. Cancelling deletion must keep the model. |
| Navigation | Check that all five tabs, detail views and sheets use compact titles in the top bar. Search and filter controls should sit below the title. |
| Queue | Check the title sits above Open/Closed. Tap each count and check the list matches. Assign a printer, mark a request Failed and check it stays under Open. Connect to an older server and check the counts, printer and Failed status are absent. Swipe on each list, cancel and verify the request stays. Confirm deletion and verify it disappears. Delete a tracked request from its editor and verify its Live Activity ends. |
| Filament | Add one manually and one from the catalogue. Give one several spools, including a part-used one, and check the stock total. Add another with 0 spools and check it says No spools with no weight. Lose the connection while saving, retry and check nothing is added twice. Measure a spool and verify the history. Log a print and check the balance. Cancel a swipe deletion, then confirm it. Verify stock excludes the archived filament and print history remains. Repeat using the filament actions menu. |
| Live Activity | Pin a request, lock the phone, refresh and stop. On a supported iPhone check the expanded Dynamic Island. Confirm no credentials appear. |
| Printers | Check status only. Open a printer with no connection and check it explains why there is no status and offers no tracking. Check Send leaves it out. Connect to an older server and check its printers still show their status. Use Demo for sending and starting jobs. |
| Maintenance | Check the badge on Printers matches the count in the notice. Open a due task, record it and check it leaves the due list. Undo it, cancelling first. Check a printer that is not a Bambu Lab says it has no schedule, and one with no recent prints says its count may be low. Use a token without `print:write` and check tasks can be read but not recorded. Use a viewer account, then an older server, and check maintenance is absent and Printers still works. |
| Accessibility | Check large Dynamic Type, VoiceOver action names, a narrow screen and long labels. |

For release candidates open Release on a clean simulator and confirm it goes
to setup without the demo workshop.

## Android

Run `./android/verify.sh` from the root with JDK 17, Python 3, Android SDK
platform 36 and Build Tools 35.0.0. The wrapper downloads Gradle. The first
test run also downloads Robolectric’s API 35 runtime. No emulator, server,
printer or release signing key is needed.

- API tests use a loopback mock server to verify direct HTTPS addresses,
  rejection of redirects and bad credentials, and unique idempotency keys.
- Debug tests exercise the synthetic workshop, creator filtering, queue
  cancellation and deletion, catalogue temperatures, spool history, print
  deductions, maintenance records, read-only access and explicit printer
  confirmation.
- Release tests check that a clean install opens setup. The verification
  script checks both APKs for the expected presence or absence of the
  workshop class and eight gallery files. The welcome vase is shared artwork.
- Both variants run Android lint. GitHub uploads reports and demo-only
  screenshots from `android/app/build/screenshots/` for visual review.

Before publishing, check TalkBack, large font sizes, light and dark themes,
rotation, notification permissions, lock-screen refresh and disconnect on a
device. Use disposable credentials for HTTPS restore and offline recovery.
Only use the offline demo for printer job actions.
