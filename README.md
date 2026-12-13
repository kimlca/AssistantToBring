# AssistantToBring

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-green.svg)

Android app that moves new items from voice assistants to the shopping list
app **Bring!**:

- from a **Google Keep** list that **Gemini** fills by voice, and
- from the **Amazon Alexa** shopping list.

Since Google ended the Assistant integration for third-party lists in June
2023, you cannot fill Bring! by voice through Google any more. Gemini still
writes to Google Keep, and Alexa writes to its own list. This app copies the
new items from there to Bring! and then checks them off (or deletes them) in
the source.

```
Gemini ──► Google Keep list ──┐
                              ├──► AssistantToBring ──► Bring! list
Alexa ───► Alexa list ────────┘           │
   ▲                                      │
   └─ check off / delete ◄────────────────┘  only after Bring! confirmed the item
```

- **Runs entirely on the phone.** No server, no analytics, no crash
  reporting, no account with the developer.
- **Nothing gets lost.** An item is only touched in Keep or Alexa after
  Bring! has confirmed it. If in doubt, the app stops instead of deleting.
- **English or German**, following the phone's language (on Android 13 and
  later also selectable per app in the system settings).

> [!IMPORTANT]
> Google Keep, Alexa and Bring! offer no official interface for this. The app
> uses the unofficial interfaces of their own apps. Read
> [Limits and risks](#limits-and-risks) before you use it.

## Contents

- [Features](#features)
- [Installation and updates](#installation-and-updates)
- [Setup](#setup)
- [Using the app](#using-the-app)
- [Your data and credentials](#your-data-and-credentials)
- [Limits and risks](#limits-and-risks)
- [Error messages](#error-messages)
- [For developers](#for-developers)
- [License](#license)

## Features

| | |
|---|---|
| **Sources** | A Google Keep list (e.g. the one Gemini writes to) and an Alexa list (usually the shopping list) |
| **Target** | Any Bring! list of your account |
| **Transfer** | On a tap, or automatically every 15 minutes in the background |
| **Afterwards** | Check off (default), delete, or leave the item in the source |
| **Bring! articles** | Texts are matched against Bring!'s article catalog, so "2 Liter Milch" becomes the article "Milch" with the note "2 Liter" and its icon |
| **Connection alerts** | A notification when a sign-in expires or a service stops answering, repeated daily |
| **Updates** | The app finds new versions on GitHub, checks them and installs them |

### Status

The app is a personal project and still young. Each step is tested on a real
phone before it counts as done.

| Step | What it does | Status |
|---|---|---|
| K1, K2 | Google sign-in, choose the Keep list, preview | works on the device (v0.1.0) |
| A1 | Amazon sign-in, choose the Alexa list, preview | works on the device (v0.1.0) |
| B | Bring! sign-in, choose the target list | works on the device (v0.1.0) |
| S | Transfer to Bring! | works on the device (v0.2.0) |
| N | Connection alerts | built, device test pending (v0.3.0) |
| K3 / A3 | Check off or delete in Keep and Alexa | built, device test pending |
| W | Automatic transfer every 15 minutes | built, device test pending |
| U | In-app updates from GitHub releases | built, device test pending |

## Installation and updates

- Requires **Android 10** or newer (the Gemini app needs the same).
- Download `AssistantToBring-x.y.z.apk` from the
  [Releases](https://github.com/kimlca/AssistantToBring/releases) page, open
  it on the phone and allow installing from that source when Android asks.
- **Updates from inside the app:** *Settings → Updates → Check for updates*.
  The app also checks once a day and shows a notification when a new
  version is out. *Download and install* fetches the APK from the GitHub
  release, checks its size and SHA-256 checksum against GitHub's, checks
  that it is signed with the same key as the installed app, and hands it to
  Android's installer. The first time, Android asks you to allow the app to
  install updates.
- Updates install over the existing app and keep all sign-ins. **Do not
  uninstall the app before an update:** that deletes all sign-ins.
- Test versions are published as *prereleases*. The switch *Include test
  versions* decides whether the app offers them.

## Setup

Everything happens in the app; no PC is needed. The app has three pages at
the bottom: **Overview**, **Connections** and **Settings**. Under
*Connections* you switch between Google Keep, Alexa and Bring!.

### 1. Google Keep

1. Tap **Sign in with Google**. Google's own sign-in page opens inside the
   app (`accounts.google.com`).
2. Sign in with the Google account that holds the Keep list and agree.
3. The app closes the page itself and shows how many Keep lists it sees.
4. Under **Inbox list**, choose the list Gemini writes to. The app shows its
   open items.

The app never sees your Google password. It only receives a one-time token
from the sign-in page, exchanges it for lasting access and then deletes all
cookies of the page. If the sign-in page does not work, *Advanced* offers a
field to paste a token. Never enter or share tokens anywhere else.

### 2. Amazon Alexa (optional)

1. Tap **Sign in with Amazon**. Amazon's own sign-in page opens, including a
   two-factor code if you use one.
2. The app closes the page itself and registers with Amazon as the device
   "AssistantToBring".
3. Under **Alexa list**, choose the list (usually the shopping list).

Signing out in the app deletes the access on the phone. To revoke it
completely, deregister "AssistantToBring" in your Amazon account under
*Content and Devices → Devices*.

### 3. Bring!

1. Enter the e-mail address and password of your Bring! account and tap
   **Sign in**. Bring! has no sign-in page the app could show, so the app
   sends both to Bring! once. **The password is not stored.**
2. If you sign in to Bring! with Google or Apple, your account has no
   password yet. Set one in the Bring! app with "Forgot password".
3. Under **Bring! list**, choose the target list. For a first test, create a
   separate list in Bring!, e.g. "Test".
4. Optional: under **Test item**, type something like `2 Liter Milch` and tap
   **Add** to see how the app maps a text.

## Using the app

### Overview

The **Overview** page shows the transfer card with **Transfer now**, the
target list and how many items are waiting, and one line per connection:
green when it works, red when it needs you. Tap a line to open that
connection. A banner appears when notifications are off or an update is
available.

### Transfer

**Transfer now** reads Keep and Alexa, sends every new item to the Bring!
list and reads the Bring! list again to check that the items arrived.

- Each item is sent only once, also when you tap again or the app is
  interrupted.
- *Settings → Transfer → Afterwards in Keep and Alexa*:
  - **Check off** (default): the item stays in the list as done.
  - **Delete**: the item disappears from the list.
  - **Leave unchanged**: the item stays open.
- Only items that were not changed since they were sent are checked off or
  deleted. Keep is read again right before; Alexa refuses an edited item by
  itself (the request carries the item's version).
- *Settings → Transfer → Automatically every 15 minutes* runs the transfer in
  the background while the phone is online. Android may delay it, e.g. in
  battery saver mode. It is off until you turn it on.
- An article that is already on the Bring! list is not added a second time.
  If Bring! has it with another note ("1 Liter" against "2 Liter"), the item
  stays open in Keep or Alexa, so the quantity is not lost.
- If one source fails (e.g. the Alexa sign-in expired), the other one is
  still transferred.

How items are named in Bring!: the app matches the text against Bring!'s
article catalog in the language of the list. "Sahne" in a German list becomes
the catalog article "Rahm" (shown as "Sahne", with icon). A text is only split
into article and note when the rest is clearly a catalog article; anything
else goes to Bring! unchanged.

### Connection alerts

Every 6 hours, when the phone is online, the app checks Google Keep, Alexa
and Bring! in the background. It only reads; nothing is transferred or
changed.

- **Sign-in no longer accepted** (e.g. Bring! password changed, Amazon device
  removed): a notification at once, because only you can fix it.
- **Other problems** (server not reachable, error answer, changed interface):
  only if the problem is still there at the next check.
- While the problem lasts, the notification comes back **once a day**. It
  disappears once the connection works again.

*Settings → Connection alerts* asks for the notification permission (Android
13 and later), shows what the last check found, and has **Check now** and
**Test notification**.

### Is it still working?

With the automatic transfer on, the transfer card shows the time of the
**last automatic run**, also when there was nothing to do. If no automatic run
came for 4 hours, the card says so and a notification appears, usually
because Android stopped the app to save battery (see Background below).

An item that Bring! has not confirmed, or that was not checked off or deleted,
for more than a day is listed on the card and reported with a notification.
It stays open in Keep or Alexa and is tried again; nothing is lost.

Runs that had nothing to do do not contact Bring! and are not added to the
run log.

### Background

Android saves battery by delaying or stopping apps that run in the
background. *Settings → Background* shows two settings and opens the matching
Android page for each:

- **Battery: unrestricted** (*Allow*): Android does not stop the automatic
  transfer and the checks to save battery.
- **Do not pause when unused**: Android does not pause the app after months
  without opening it.

On Samsung phones also add the app under *Settings → Battery → Background
usage limits → Never sleeping apps*. The overview shows a notice while the
battery is restricted.

## Your data and credentials

- Everything stays on the phone. The app talks only to Google, Amazon and
  Bring!, to `web.getbring.com` for Bring!'s article catalog and to
  `api.github.com` / `github.com` for updates (no account, no personal data).
- Credentials are stored **encrypted** (AES-256-GCM) with a key in the
  Android Keystore, which never leaves the device.
- They are excluded from Android backups and device transfer. On a new phone,
  sign in again.
- The app never writes tokens, cookies or passwords to logs or error messages.
- Signing out deletes the stored credentials for that service.

### Why no item gets lost

- An item is checked off or deleted in Keep or Alexa **only after Bring! has
  confirmed it.**
- If Bring! fails, the item stays in the source and is tried again on the
  next run.
- If the app is interrupted between "added to Bring!" and "checked off in the
  source", the next run only finishes that step. It does not add the item to
  Bring! a second time.
- If an answer looks unexpected, the app stops and shows the error instead of
  deleting anything.

## Limits and risks

- Google Keep, Alexa and Bring! offer **no official interface** for this. The
  app uses the unofficial interfaces of their own apps, as long-standing
  open-source projects do (gkeepapi, ioBroker, Home Assistant). They can
  change at any time; the app then shows an error until it is updated.
- Towards Google the app identifies itself like the Keep app, towards Amazon
  like the Alexa app. This may be against the terms of service of these
  companies. No account blocks are known from the projects that do the same,
  but they cannot be ruled out. **Use it at your own risk.**
- Alexa has only been tested against amazon.de.
- The app is a personal project. It comes without warranty (see the
  [license](LICENSE)).

## Error messages

| Message | Meaning | What to do |
|---|---|---|
| No connection | No network | Check the network and try again |
| `BadAuthentication` (Google) | Google rejected the token | Sign in again; if it persists, open an issue |
| Sign-in expired / no longer readable | The stored sign-in was revoked or cannot be decrypted (e.g. after resetting the screen lock) | Sign in again |
| Bring! rejected e-mail address or password | Wrong credentials | Check them in the Bring! app |
| Too many requests | The service limits the app | Try again later |
| Responds differently than expected | The unofficial interface may have changed | Open an issue with a screenshot |
| No releases found (Updates) | GitHub did not answer with releases | Check later; the releases page has all versions |

When you report a problem, *Settings → About → Copy diagnostic report* copies
a short text with versions, settings, connection states and the last runs.
Paste it into the issue. It contains no passwords, tokens, e-mail addresses,
list names or items. **Never include tokens, cookies, passwords or e-mail
addresses** yourself, not even in screenshots.

---

## For developers

### Technology

| | |
|---|---|
| Language / UI | Kotlin 2.5, Jetpack Compose (BOM 2026.12.00), Material 3 |
| Build | Gradle 9.9.4 (wrapper), Android Gradle Plugin 9.5.3, Kotlin DSL, version catalog (`gradle/libs.versions.toml`) |
| Libraries | OkHttp 5.5 (MockWebServer in tests), kotlinx-serialization-json, kotlinx-coroutines, AndroidX Lifecycle, WorkManager |
| minSdk | **29 (Android 10)**: the Gemini app itself requires Android 10 |
| compileSdk / targetSdk | 37.2 / 37 |
| Languages | English (`res/values`, default) and German (`res/values-de`); every text needs both |

### Building

Requirements: JDK 17 or newer and an Android SDK with `platforms;android-37.2`.
Put the SDK path in `local.properties` (`sdk.dir=…`); the file is not
committed.

```bash
./gradlew testDebugUnitTest  # unit tests on the JVM
./gradlew lintDebug
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # minified (R8); signed only with the release key
./gradlew connectedDebugAndroidTest  # tests against the real Keystore, needs a device
```

The Gradle configuration cache is off because the release build otherwise
fails on the Compose compiler plugin (see `gradle.properties`).

### Project structure

Single module `:app`, package `io.github.kimlca.assistanttobring`.

| Package | Contents |
|---|---|
| `core/` | `Secret` (hides its value in `toString`), `SecretStore` (Keystore-encrypted files), `AccessToken`, atomic file writes |
| `keep/` | Google sign-in (port of gpsoauth), Keep API `notes/v1/changes` (after gkeepapi), local copy, check off / delete |
| `alexa/` | Amazon sign-in and device registration (after alexa-cookie2), Alexa lists API v2 (after alexa-remote) |
| `bring/` | Bring! sign-in and token refresh, lists API, article catalog, text → article mapping (after bring-api) |
| `sync/` | Transfer with a journal (nothing sent twice or lost), settings, 15-minute background worker |
| `health/` | Background check of the connections every 6 hours, alert rules, transfer watch (stalled runs, stuck items), background settings, diagnostic report, system notifications |
| `update/` | GitHub releases client, download check (size, SHA-256, signing certificate), package installer |
| `ui/` | Compose screens: `home/` (overview, connections), `settings/`, one section per service, shared WebView sign-in |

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
   verifies with `apksigner` and publishes `AssistantToBring-x.y.z.apk` as
   release `vx.y.z`. The in-app update looks for exactly that asset name.

`verify.yml` runs on every push and pull request without secrets (tests,
lint, unsigned release build).

The signing key is kept outside the repository (`signing/`, `*.jks` and
`keystore.properties` are ignored). Releases are signed with the repository
secrets `SIGNING_KEY_BASE64` and `SIGNING_PASSWORD`. The key must never
change, or installed apps can no longer be updated.

### Contributing

Issues and pull requests are welcome. Please:

- never put credentials, tokens, cookies or personal data into code, tests,
  logs, issues or screenshots; tests use made-up responses;
- keep every user-facing text in English and German;
- run `./gradlew testDebugUnitTest lintDebug` before opening a pull request.

## License

Copyright (C) 2026 kimlca

AssistantToBring is free software: you can redistribute it and/or modify it
under the terms of the **GNU General Public License** as published by the
Free Software Foundation, either version 3 of the License, or (at your
option) any later version. It is distributed in the hope that it will be
useful, but **without any warranty**. See [LICENSE](LICENSE).

The protocol code follows MIT-licensed projects; their notices are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md):
[gpsoauth](https://github.com/simon-weber/gpsoauth),
[gpsoauth-java](https://github.com/rukins/gpsoauth-java),
[gkeepapi](https://github.com/kiwiz/gkeepapi),
[alexa-cookie2](https://github.com/Apollon77/alexa-cookie),
[alexa-remote](https://github.com/Apollon77/alexa-remote),
[bring-api](https://github.com/miaucl/bring-api).

Bring!, Google Keep, Gemini and Alexa are trademarks of their owners. This
app is not affiliated with, endorsed or sponsored by them.
