# App Store listing: PrintBench Pocket

Copy for App Store Connect, field by field. Character counts are shown where
Apple sets a limit. Anything in `[square brackets]` is yours to fill in before
submitting.

Don't commit real review credentials to this file. Put them straight into
App Store Connect.

---

## App information

| Field | Value |
| --- | --- |
| Name (30) | PrintBench Pocket |
| Bundle ID | `com.owlmedia.printbench` |
| Primary category | Utilities |
| Secondary category | Productivity |
| Age rating | 4+ (answer "None" to every content question) |
| Price | Free |
| Devices | iPhone only, iOS 17 or later |
| Copyright | © 2026 Owl Media |

### Subtitle (30 characters max)

Pick one:

- `Your 3D printing workshop` (25)
- `Queue, filament and printers` (28)
- `Self-hosted 3D print manager` (28)

The first reads best next to the name. The third is better for search if
people are looking for a self-hosted tool.

### Keywords (100 characters max)

```
3d,printer,filament,spool,queue,stl,3mf,model,library,maker,workshop,inventory,farm,self-hosted,log
```

That's 99 characters. A few notes on how they were chosen:

- No spaces after commas. Apple counts them and you'd lose about 14 characters.
- Words already in the name and subtitle ("PrintBench", "Pocket", "printing")
  are left out because Apple indexes those anyway.
- No other brands (Printables, Thingiverse, Bambu, OctoPrint and so on).
  Using someone else's trademark in keywords is a common reason for rejection
  under guideline 2.3.7.

### Promotional text (170 characters max)

You can change this whenever you like without sending a new build.

```
Your model library, print queue and filament stock, straight from your own PrintBench server. Pin a print to the Lock Screen and keep an eye on it from anywhere.
```

### URLs

| Field | Value |
| --- | --- |
| Support URL (required) | `https://docs.printbench.app` or `[support page]` |
| Marketing URL (optional) | `[https://printbench.app]` |
| Privacy Policy URL (required) | `[privacy policy page]` |

Apple won't accept the submission without a privacy policy URL. A short page
is enough. Suggested wording is in the [privacy section](#privacy-policy-wording).

---

## Description (4,000 characters max)

```
PrintBench Pocket is the iPhone companion to PrintBench, the self-hosted app for running a 3D printing workshop. It connects straight to your own server, so your models, print queue and filament stock come with you when you leave the desk.

FIND A MODEL AND QUEUE IT
Search your libraries, scroll through thumbnails and open any model to see its files, notes, creator and collections. Tap a creator or collection to see the rest of their models. Like the ones you keep coming back to, tidy up names and notes, add models to a collection or move them to another library. If you find something online, paste the link from Printables, MakerWorld or Thingiverse and Pocket will import it into the library you choose.

KEEP THE QUEUE MOVING
See every open request at a glance, add new ones from any model and update the status as each job moves along. Finished and cancelled requests have their own list, so you still have a record of what was printed and what wasn't.

KNOW WHAT'S ON THE SHELF
Keep track of every filament and every spool. Add a filament by hand, or look it up by brand, material or colour in the catalogue on your server. Weigh a spool, enter the reading and the stock totals stay right. Every change is kept in a history you can look back on.

LOG PRINTS AS YOU GO
Record a print against the model you used, note how it came out and choose the spool it came from. Pocket takes the grams off that spool for you.

CHECK ON YOUR PRINTERS
See which printers are online and what state they report. If your token allows it, you can send a compatible file from a model to a printer. Files upload with the printer stopped. A print only starts if you turn on Start after upload and confirm the printer, so nothing kicks off by accident.

FOLLOW IT FROM THE LOCK SCREEN
Pin a queue request, a running print or a printer as a Live Activity. Its status shows on the Lock Screen and in the Dynamic Island on iPhones that have one. Pocket checks it every 20 seconds while the app is open, and you can tap refresh on the Lock Screen whenever you want a fresh reading.

YOUR SERVER, YOUR DATA
Pocket has no accounts or cloud service of its own, and there are no analytics or ads. It only talks to the PrintBench server you point it at, over HTTPS. Your API token is kept in the iPhone Keychain and is only ever sent to your server. Disconnect and it's removed from the phone.

WHAT YOU NEED
• A PrintBench server you can reach from your phone, with a trusted HTTPS certificate
• A personal API token, created under Account settings in PrintBench

Pocket only shows the parts of PrintBench your token and account role give you access to. A read-only token works fine if you just want to browse. Server setup, user management and logs stay on the desktop.

PrintBench Pocket is open source and licensed under AGPL-3.0.
```

---

## What's New in This Version (version 1.0)

```
The first release of PrintBench Pocket. Browse your models, manage the print queue, keep filament stock up to date, log prints and check on your printers, all from your own PrintBench server. Pin a print to the Lock Screen to follow it while you're away from the desk.
```

---

## TestFlight

These go in **TestFlight → Test Information**. Testers see the beta
description and What to Test in the TestFlight app before they install. The
beta review fields are only read by Apple, the first time you add a build for
external testers.

### Beta App Description (4,000 characters max)

```
Thanks for helping test PrintBench Pocket.

Pocket is the iPhone app for PrintBench, the self-hosted manager for 3D printing workshops. It connects to your own PrintBench server, so you can browse models, look after the print queue, keep filament stock up to date, log prints and check on your printers when you're away from the desk. You can also pin a queue request, a print or a printer to the Lock Screen as a Live Activity.

TO USE IT YOU'LL NEED
• A PrintBench server your phone can reach over HTTPS, with a trusted certificate. Self-signed certificates and addresses that redirect won't work.
• A personal API token. Create one in PrintBench under Account settings. Pocket only shows the tabs your token can use, so give it access to anything you want to try.

A FEW THINGS TO KNOW
This is a beta, so expect some rough edges. Test against data you don't mind changing, or use a read-only token if you just want to look around. Sending files to a printer needs printer send access on your token. Even then, a print only starts if you turn on Start after upload and confirm the printer.

Pocket doesn't collect analytics. Feedback and crash reports you send through TestFlight do come to us, so please keep server addresses, tokens and anything private out of your screenshots.
```

### Feedback email

`[beta feedback address]`. TestFlight shows this to testers, so use a
shared inbox rather than a personal address.

### What to Test (4,000 characters max, one per build)

For the first build:

```
This is the first beta. Here's what we'd most like you to try.

• Connecting: set up Pocket with your server address and token. If it won't connect, tell us what the error said and how your server is hosted (reverse proxy, subfolder, home network and so on).
• Models: search, open a few models and follow a creator or collection. Try importing a model from a link.
• Queue: add a model to the queue, change a request's status and delete one.
• Filaments: add a filament from the catalogue, add a spool and enter a weight.
• Prints: log a print against a spool and check the grams came off the right one.
• Live Activities: pin something to the Lock Screen, lock your phone for a while, then tap refresh. Tell us if it goes stale or stops updating.
• Large text and VoiceOver: if you use either, we'd love to know where things don't read well.

To send feedback, take a screenshot and tap Share Beta Feedback, or open TestFlight and choose Send Beta Feedback. Tell us what you expected to happen and what happened instead. Include your PrintBench server version if it's a connection problem.
```

For later builds, keep it short and say what's changed, for example:

```
Fixes the queue not refreshing after you change a request's status. Please check that updates now show up straight away, both in the list and on the Lock Screen.
```

### Beta App Review information

External testing needs one review by Apple first. Use the same details as
[App Review](#app-review-information):

| Field | Value |
| --- | --- |
| Sign-in required | Yes |
| User name | `https://demo.printbench.app` |
| Password | `[API token]` |
| Contact | Same as App Review |

Notes (4,000 characters max):

```
PrintBench Pocket connects to a self-hosted PrintBench server. We've set up a test server with sample data for you.

1. Open the app and tap Get started.
2. Enter the server address from the User name field: https://demo.printbench.app
3. Tap Continue, paste the API token from the Password field, then tap Verify connection.
4. Tap Open PrintBench.

You can then browse models, change the queue, add filaments and log prints. To try a Live Activity, open a queue request, tap Start Live Activity and lock the phone. The test server has no printers connected, so the Printers tab is empty. Anything you change is cleared at midnight UTC.
```

Also fill in **Marketing URL** and **Privacy Policy URL** on the same page.
Use the values from [URLs](#urls).

---

## App Review information

Release builds don't include the offline demo that debug builds open with. The
reviewer has nothing to look at unless they can reach a real server. This is
the most likely reason for a first rejection (guideline 2.1, "unable to
review"), so get it ready before submitting.

### Before you submit

Use the public demo at `https://demo.printbench.app`. It already has sample
models, queue requests, filaments and prints. It resets to that
sample content every night at midnight UTC, and the reset also rebuilds a
token-only **App Review** account that holds a fixed API token. The token keeps
working through every reset. Anything the reviewer changes is cleared overnight.

1. Generate a token once and keep it in the team password manager:

   ```sh
   node -e "console.log('pb_pat_' + require('crypto').randomBytes(32).toString('base64url'))"
   ```

2. Set it as `DEMO_REVIEW_TOKEN` on both the web and worker services of the
   demo deployment, then redeploy. The worker writes the account as soon as it
   starts, so you don't have to wait for the reset.
3. Check it before submitting:

   ```sh
   curl -s -H "Authorization: Bearer $DEMO_REVIEW_TOKEN" https://demo.printbench.app/api/v1/me
   ```

   It should return the App Review account. A `403 Not available in the demo`
   means the web service doesn't have the token.
4. Leave the token in place until the review is finished, and for a few days
   after. Reviewers sometimes come back later. To rotate it, change the
   variable and redeploy. The old token stops working immediately.

The demo has no printers connected and refuses to send files to them, so the
token doesn't include `printer:send` and the Printers tab is empty. The notes
below explain this to the reviewer.

### Sign-in information

App Store Connect only has username and password fields. Use them like this:

| Field | Value |
| --- | --- |
| Sign-in required | Yes |
| User name | `https://demo.printbench.app` (server address) |
| Password | `[API token]` |

### Contact information

| Field | Value |
| --- | --- |
| First name | `[ ]` |
| Last name | `[ ]` |
| Phone | `[ ]` |
| Email | `[ ]` |

### Notes (4,000 characters max)

```
Thanks for taking a look at PrintBench Pocket.

Pocket is a companion app for PrintBench, a self-hosted 3D printing workshop manager. People run PrintBench on their own server, and Pocket connects to it. There's no PrintBench account system or cloud service run by us, so we've set up a test server for you.

HOW TO SIGN IN
1. Open the app and tap Get started.
2. On "Find your server", enter the address in the User name field above: https://demo.printbench.app
3. Tap Continue and paste the API token from the Password field above.
4. Tap Verify connection. Pocket shows the account name and which tabs the token can use.
5. Tap Open PrintBench.

THINGS TO TRY
• Models: search, open a model, tap a creator or collection, and long-press a card to add it to the queue.
• Queue: open a request and change its status. Swipe left to delete (it asks you to confirm first).
• Filaments: tap + to add one by hand or from the catalogue, then add a spool.
• Prints: log a print and pick a spool. The grams come off that spool's balance.
• Printers: the test server has no printers connected, so this tab shows its empty state.
• Live Activity: open an open queue request and tap Start Live Activity, then lock the phone. The status appears on the Lock Screen and in the Dynamic Island. Tap the refresh arrow to update it.
• Tap the PrintBench mark at the top to see the connection details or disconnect.

The test token doesn't include printer send access, so the Send to printer action is hidden. Uploads default to leaving the printer stopped, and starting a print needs an extra toggle and a confirmation.

OTHER NOTES
• Accounts: Pocket can't create accounts. Accounts are made by the person who runs the PrintBench server, so there's no in-app sign-up or account deletion. Disconnecting removes the token from the device, and the server admin can revoke it at any time.
• Local network: Pocket asks for local network access because many people run PrintBench at home on their own network. You can decline. The test server is public, so it doesn't need local network access.
• Model imports: the import option takes a public model page link from Printables, MakerWorld or Thingiverse. The PrintBench server does the download, not the phone.
• Privacy: the app sends data only to the server the user enters. We don't collect anything and there are no third-party SDKs.
```

---

## App Privacy (nutrition label)

Answer **"No, we do not collect data from this app."**

Apple counts data as "collected" when it leaves the device in a way you or
a third party can access. Pocket only talks to a server the user controls,
with no analytics, crash reporting or third-party SDKs, so this answer is
accurate. Look at it again if you ever add any of those.

### Privacy policy wording

A short page at your privacy policy URL is enough. Something like:

> **PrintBench Pocket privacy policy**
>
> PrintBench Pocket connects your iPhone to a PrintBench server that you or
> your organisation runs. The app sends your requests and your API token only
> to the server address you enter. Your token is stored in the iPhone Keychain
> on this device only.
>
> We (Owl Media) don't run a service behind the app. We don't receive, store
> or share any of your data, and the app contains no analytics, advertising
> or tracking. Whoever runs your PrintBench server is responsible for the data
> held on it.
>
> Disconnecting in the app removes your token from the phone. Deleting the app
> removes everything else it stored.
>
> Questions: [contact email]

---

## Other submission answers

| Question | Answer |
| --- | --- |
| Export compliance: uses encryption? | Yes, but only exempt encryption (standard HTTPS through Apple's frameworks). Choose "None of the algorithms mentioned above". To skip the question on every build, add `ITSAppUsesNonExemptEncryption` = `NO` to `ios/Pocket/Info.plist`. |
| Content rights: third-party content? | No. Models shown belong to the user's own server. |
| Advertising identifier (IDFA) | No |
| Sign in with Apple needed? | No. Pocket has no account system of its own (guideline 4.8 doesn't apply). |
| Made for Kids | No |

---

## Screenshots

Apple needs a 6.9-inch iPhone set (1320 × 2868). Smaller sizes can be scaled
from it. Running `bundle exec fastlane smoke target:ios` gives clean captures
from the demo workshop, but they show the **Demo** badge. Hide the badge or
take the shots from a release build connected to the review server, so the
screenshots match what customers will see (guideline 2.3.3).

Suggested order and captions:

1. Models grid: "Your whole model library, on your phone"
2. Model details: "Files, notes, creators and collections"
3. Queue: "See what's printing next"
4. Filaments: "Spools and stock, always up to date"
5. Lock Screen Live Activity: "Follow a print from the Lock Screen"
6. Connection setup: "Connects to your own server. Nothing in between."
