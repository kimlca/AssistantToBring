# AssistantToBring

Android app that moves new items from voice assistants to the shopping list
app **Bring!**:

- from a **Google Keep** list that **Gemini** fills by voice, and
- from the **Amazon Alexa** shopping list.

Why: since Google shut down the Assistant integration for third-party lists on
2023-06-20, Bring! can no longer be filled by voice through Google. Gemini
still writes to Google Keep and Alexa to its own list. This app moves the
items from there to Bring!.

```
Gemini ──► Google Keep list ("inbox") ──┐
                                        ├──► AssistantToBring ──► Bring! list
Alexa ───► Alexa shopping list ─────────┘           │
   ▲                                                │
   └──── delete item ◄──────────────────────────────┘  (only after Bring! confirmed it)
```

Everything runs on the phone. There is no server, no analytics and no crash
reporting. The app is in English, or in German when the phone is set to
German (on Android 13 and later also selectable per app in the system
settings).

## Status

The app is under construction. It signs in to all three services, copies new
items to Bring! (on **Transfer now**, or every 15 minutes if you turn that
on) and then checks them off or deletes them in Keep and Alexa. Checking off
and the automatic run are built but not yet tested on a device.

| Step | What it does | Status |
|---|---|---|
| K1 | Google sign-in inside the app, read the Keep lists | **works on the device** |
| K2 | Choose the Keep inbox list, preview of the items that would be moved | **works on the device** (v0.1.0) |
| A1 | Amazon sign-in inside the app, choose the Alexa list, preview | **works on the device** (v0.1.0) |
| B | Bring! sign-in, choose the target list, add a test item | sign-in and list **work on the device** (v0.1.0) |
| S | Transfer from Keep and Alexa to Bring! with "Transfer now", without deleting in the source | **works on the device** (v0.2.0) |
| N | Notification when a connection stops working or a sign-in expires, repeated daily | built, device test pending (v0.3.0) |
| K3 / A3 | Check off or delete in Keep or Alexa, only after Bring! confirmed the item | built, device test pending |
| W | Automatic run every 15 minutes | built, device test pending |

## Installation

- Requires **Android 10** or newer (the Gemini app needs the same).
- The APK is published on the
  [Releases](https://github.com/kimlca/AssistantToBring/releases) page as
  `AssistantToBring-x.y.z.apk`. No version has been published yet.
- Open the APK on the phone and allow installing from that source when
  Android asks.
- **Updates install over the existing app** and keep all sign-ins, because
  every release is signed with the same key. Do not uninstall the app before
  an update: that deletes all sign-ins.

## Setup

All steps happen in the app. No PC is needed. Each service has its own card
on the start screen.

### 1. Google Keep

1. Tap **Sign in with Google**. Google's own sign-in page opens inside the
   app (`accounts.google.com`).
2. Sign in with the Google account that holds the Keep list and agree.
3. The app closes the page itself and shows how many Keep lists it sees.
4. Under **Inbox list**, choose the list Gemini writes to. The app shows its
   open items. Checked items stay untouched in Keep.

The app never sees your Google password. It only receives a one-time token
from the sign-in page, exchanges it for lasting access and then deletes all
cookies of the page. If the sign-in page does not work, "Advanced" offers a
field to paste a token. Never enter or share tokens anywhere else.

### 2. Amazon Alexa (optional)

1. Tap **Sign in with Amazon**. Amazon's own sign-in page opens, including a
   two-factor code if you use one.
2. The app closes the page itself and registers with Amazon as the device
   "AssistantToBring".
3. Under **Alexa list**, choose the list (usually the shopping list). Completed
   items stay untouched in Alexa.

Signing out in the app deletes the access on the phone. To revoke it
completely, deregister "AssistantToBring" in your Amazon account under
*Content and Devices → Devices*.

### 3. Bring!

1. Enter the e-mail address and password of your Bring! account and tap
   **Sign in**. Bring! has no sign-in page the app could show, so the app
   sends both to Bring! once. **The password is not stored.** The app keeps
   only the access Bring! returns.
2. If you sign in to Bring! with Google or Apple, your account has no
   password yet. Set one in the Bring! app with "Forgot password" and the
   same e-mail address.
3. Under **Bring! list**, choose the target list. For a first test, create a
   separate list in Bring!, e.g. "Test".
4. Under **Test item**, type something like `2 Liter Milch` or `sahne` and
   tap **Add**. The app shows how it maps the text, adds it and reads the
   list again to confirm. The item should appear in the Bring! app with its
   icon.

### 4. Transfer

Tap **Transfer now** at the top of the start screen. The app reads Keep and
Alexa, sends every new item to the Bring! list and then reads the Bring! list
again to check that the items arrived. The card shows how many items are
waiting per source and what the last runs did.

- The app remembers which items it has already transferred and sends each
  only once, also when you tap again.
- **Afterwards in Keep and Alexa** you choose what happens to an item once
  Bring! has confirmed it:
  - **Check off** (default): it stays in the list as done, and you can bring
    it back there.
  - **Delete**: it disappears from the list.
  - **Leave unchanged**: it stays open.
- Only items that were not changed since they were sent are checked off or
  deleted. Keep is read again right before; Alexa refuses an edited item by
  itself (the request carries the item's version).
- **Automatically every 15 minutes**: a switch on the same card. The run then
  happens in the background while the phone is online; Android may delay it,
  e.g. in battery saver mode. It is off until you turn it on.
- An article that is already on the Bring! list is not added a second time.
  If Bring! has it with another note (e.g. "1 Liter" against "2 Liter"), the
  item stays open in Keep or Alexa, so the quantity is not lost.
- If you edit an item in Keep or Alexa, it counts as new and is sent again.
- If one source fails (e.g. Alexa sign-in expired), the other is still
  transferred.

How items are named in Bring!: the app matches the text against Bring!'s
article catalog in the language of the list. "Sahne" in a German list becomes
the catalog article "Rahm" (shown as "Sahne", with icon). "2 Liter Milch"
becomes "Milch" with the specification "2 Liter". A text is only split when
the rest is clearly a catalog article; anything else goes to Bring! unchanged
as an own item.

### 5. Connection alerts

Every 6 hours, when the phone is online, the app checks Google Keep, Alexa
and Bring! in the background. It only reads; nothing is transferred or
changed. If a connection stops working, you get an Android notification:

- **Sign-in no longer accepted** (e.g. Bring! password changed, Amazon
  device removed): notification at once, because only you can fix it.
- **Other problems** (server not reachable, error answer, changed interface):
  only if the problem is still there at the next check, so a short outage
  does not bother you.
- While the problem lasts, the notification comes back **once a day**.
  Once the connection works again, or you sign in again in the app, it
  disappears.

On Android 13 and later the app needs your permission for notifications.
The card **Connection alerts** on the start screen asks for it, shows what
the last check found, and has **Check now** and **Test notification**.
Android may delay background checks when the battery is low or the phone has
not been used for a while.

## Your data and credentials

- Everything stays on the phone. The app talks only to Google, Amazon and
  Bring!, plus `web.getbring.com` for Bring!'s article catalog.
- Credentials are stored **encrypted** with a key in the Android Keystore
  (AES-256-GCM), which never leaves the device.
- They are excluded from Android backups and from device transfer. On a new
  phone, sign in again.
- The app never writes tokens, cookies or passwords to logs or error messages.
- Signing out in the app deletes the stored credentials for that service.

## No item gets lost

- An item is checked off or deleted in Keep or Alexa **only after Bring! has
  confirmed it.**
- If Bring! fails, the item stays in the source and is tried again on the
  next run.
- If the app is interrupted between "added to Bring!" and "checked off in the
  source", the next run only finishes that step. It does not add the item to
  Bring! a second time.
- An item that was edited in the meantime is not checked off or deleted; it
  counts as new.
- If an answer looks unexpected, the app stops and shows the error instead of
  deleting anything. If one service fails, the others keep working.

## Limits and risks

- Google Keep, Alexa and Bring! offer no official interface for this. The app
  uses the **unofficial** interfaces of their own apps, as long-standing
  open-source projects do (gkeepapi, ioBroker/Home Assistant). They can
  change at any time. Then the app shows an error until it is updated.
- Towards Google the app identifies itself like the Keep app, towards Amazon
  like the Alexa app. No account blocks are known from the projects that do
  the same, but they cannot be ruled out.
- Alexa: the app takes the country site (e.g. amazon.de) from the Amazon
  account and uses amazon.de if Amazon does not say. It has only been
  planned and tested against amazon.de.

## Error messages

| Message | Meaning | What to do |
|---|---|---|
| No connection | No network | Check the network and try again |
| `BadAuthentication` (Google) | Google rejected the token | Sign in again; if it persists, report it |
| Sign-in expired / no longer readable | The stored sign-in was revoked or cannot be decrypted (e.g. after resetting the screen lock) | Sign in again |
| Bring! rejected e-mail address or password | Wrong credentials | Check them in the Bring! app |
| Too many requests | The service limits the app | Try again later |
| Responds differently than expected | The unofficial interface may have changed | Report it with a screenshot |

---

## For developers

### Technology

| | |
|---|---|
| Language / UI | Kotlin 2.5, Jetpack Compose (BOM 2026.12.00), Material 3 |
| Build | Gradle 9.9.4 (wrapper), Android Gradle Plugin 9.5.3, Kotlin DSL, version catalog (`gradle/libs.versions.toml`) |
| Libraries | OkHttp 5.5 (MockWebServer in tests), kotlinx-serialization-json, kotlinx-coroutines, AndroidX Lifecycle |
| minSdk | **29 (Android 10)**: the Gemini app itself requires Android 10 |
| compileSdk / targetSdk | 37.2 / 37 (Android 17): the current AndroidX libraries require compileSdk ≥ 37.1 |
| Languages | English (`res/values`, default) and German (`res/values-de`); every text needs both |

### Building

Requirements: JDK 17 or newer and an Android SDK with `platforms;android-37.2`.
Put the SDK path in `local.properties` (`sdk.dir=…`); the file is not
committed.

```bash
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug
./gradlew assembleRelease    # minified (R8); signed only with the release key (see Release)
./gradlew testDebugUnitTest  # unit tests on the JVM
./gradlew connectedDebugAndroidTest  # tests against the real Keystore, needs a device
```

The Gradle configuration cache is off because the release build otherwise
fails on the Compose compiler plugin (see `gradle.properties`).

### Project structure

Single module `:app`, package `io.github.kimlca.assistanttobring`.

| Package | Contents |
|---|---|
| `core/` | `Secret` (hides its value in `toString`), `SecretStore` (Keystore-encrypted files), `AccessToken`, atomic file writes |
| `keep/` | Google sign-in (port of gpsoauth), Keep API `notes/v1/changes` (after gkeepapi), local copy and inbox list |
| `alexa/` | Amazon sign-in and device registration (after alexa-cookie2), Alexa lists API v2 (after alexa-remote) |
| `bring/` | Bring! sign-in and token refresh, lists API, article catalog, text → item mapping (after bring-api) |
| `sync/` | Transfer to Bring! with a journal, so nothing is sent twice or lost |
| `health/` | Background check of the connections every 6 hours (WorkManager), rules for alerts, system notifications |
| `ui/` | Compose screens: one section per service, shared WebView sign-in screen |

Plans with protocol details:
[Keep](docs/keep-integration-plan.md) (German),
[Alexa](docs/alexa-integration-plan.md) (German),
[Bring!](docs/bring-integration-plan.md).

### Release

GitHub Actions builds releases and signs them with a fixed key, so Android
installs updates over the existing app.

1. Increase `bring.versionCode` (+1) and `bring.versionName` in `gradle.properties`.
2. `CHANGELOG.md`: rename `## [Unreleased]` to `## [x.y.z]` and add a new,
   empty `## [Unreleased]` section. That section becomes the release notes.
3. Set `.release-request.json` (`enabled`, `version`, `prerelease`, unique `request_id`).
4. Merge to `main` → `.github/workflows/release.yml` tests, builds, signs,
   verifies with `apksigner` and publishes `AssistantToBring-x.y.z.apk` as release `vx.y.z`.

`verify.yml` runs on every push without secrets (tests, lint, unsigned release build).

### Signing

- EC key (P-256) in `signing/release.jks`, alias `release`, store and key
  password identical. `signing/` is in `.gitignore` and is never committed.
- Repository secrets: `SIGNING_KEY_BASE64` (keystore as Base64) and `SIGNING_PASSWORD`.
- **The key must never change.** If it is lost, the app has to be uninstalled
  and set up again.

### Working rules

- Development happens on feature branches, never directly on `main`.
- Releases only when explicitly requested.
- README, changelog, release notes and new docs are in English.
- **Credentials never go into the repo, the log or an issue.** Tests run
  against recorded, anonymised responses, never against a real account.

### Credits

The protocol code is written for this app after the source of these
MIT-licensed projects:
[gpsoauth](https://github.com/simon-weber/gpsoauth),
[gpsoauth-java](https://github.com/rukins/gpsoauth-java),
[gkeepapi](https://github.com/kiwiz/gkeepapi),
[alexa-cookie2](https://github.com/Apollon77/alexa-cookie),
[alexa-remote](https://github.com/Apollon77/alexa-remote),
[bring-api](https://github.com/miaucl/bring-api).

Bring!, Google Keep, Gemini and Alexa are trademarks of their owners. This app
is not affiliated with them.
