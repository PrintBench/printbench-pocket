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

There is no XCTest target yet. Successful compilation cannot confirm screen
behaviour. For new checks, name the user action or contract at risk, reproduce
the failure when possible and explain how the check catches it. Never remove
or weaken a check to make CI pass.

## Screen checks

Use the Debug workshop for repeatable changes. For real API checks use a
disposable instance with synthetic data and limited tokens.

| Area | Scenario and expected result |
| --- | --- |
| Connection | Launch Debug and confirm Demo. Use `-PocketSetup` with no saved connection. Reject a bad token, verify a valid one, reopen, then disconnect and confirm setup returns. |
| Access | Use a read-only token. Confirm unavailable writes cannot change data. Check error recovery with the server offline. |
| Models | Search and inspect a model with several collections. Verify the card shows creator and collection names as plain text and opens the model. Open the creator and each collection from Details. Check that only matching models appear and Back restores the previous view. Queue it and open the request. Test import, move and deletion only with disposable data. Cancelling deletion must keep the model. |
| Navigation | Check that all five tabs, detail views and sheets use compact titles in the top bar. Search and filter controls should sit below the title. |
| Queue | Check the title sits above Open/Closed. Swipe on each list, cancel and verify the request stays. Confirm deletion and verify it disappears. Delete a tracked request from its editor and verify its Live Activity ends. |
| Filament | Add one manually and one from the catalogue. Measure a spool and verify the history. Log a print and check the balance. Cancel a swipe deletion, then confirm it. Verify stock excludes the archived filament and print history remains. Repeat using the filament actions menu. |
| Live Activity | Pin a request, lock the phone, refresh and stop. On a supported iPhone check the expanded Dynamic Island. Confirm no credentials appear. |
| Printers | Check status only. Use Demo for sending and starting jobs. |
| Accessibility | Check large Dynamic Type, VoiceOver action names, a narrow screen and long labels. |

For release candidates open Release on a clean simulator and confirm it goes
to setup without the demo workshop.
