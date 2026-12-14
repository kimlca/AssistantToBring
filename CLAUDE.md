# AssistantToBring – notes for Claude

Android app that moves new items from a Google Keep list (filled by Gemini) and
the Alexa shopping list to Bring!. Everything runs on the phone: no server, no
analytics, no crash reporting. User-facing details are in `README.md`.

**Core rule:** an item is checked off or deleted in the source only after
Bring! has confirmed it. If in doubt, stop rather than delete. No item may be lost.

## Working rules

- Chat in German. Code, comments, README, CHANGELOG, release notes and new docs
  in English (the older plans in `docs/` are German).
- The owner works from a phone only (GitHub in the browser). Every setup and
  sign-in must work inside the app; never suggest adb, console or desktop steps.
- Device tests: one prerelease per step, with exact instructions what to tap
  and check; the owner reports back with screenshots.
- **Releases only on explicit request.** Otherwise no version bump, no change
  to `.release-request.json`, no merge to `main`. Work on a feature branch.
- Ask one unambiguous question at a time.

## Security (non-negotiable)

- Credentials never go into the repo, logs, chat or issues; tokens are entered
  only in the app. Test data is made up.
- Secrets live only in `SecretStore` (AES-256-GCM, Android Keystore key, one
  file per name in `noBackupFilesDir/secrets`, name as AAD, atomic writes).
  Backups and device transfer are excluded.
- Never log tokens, cookies or response bodies. Exception messages carry error
  classes, never secrets. `Secret.toString()` is `Secret(***)`. R8 strips
  `Log.v`/`Log.d` in release builds.
- Never commit signing keys (`signing/`, `*.jks`, `*.keystore`,
  `keystore.properties` are ignored). Never ask for the key in the chat.

## Status

Device-tested: Keep sign-in and list (K1, K2), Alexa sign-in and list (A1),
Bring! sign-in and target list (B), transfer (S, v0.2.0), three-tab layout and
checking off in a Keep test list (v0.4.0), and with v0.5.0 (2026-12-14):
update 0.4.0 → 0.5.0, background settings, automatic runs (W) with checking
off in the real Keep and Alexa lists, connection checks, diagnostic report.
Device test pending: delete mode, connection alert notifications (N), stalled
and stuck notifications, Bring! test item.
After v0.4.0: background settings (`health/BackgroundHealth`, as in
GalaxyTimerSync: battery unrestricted, not paused when unused); transfer watch
(`health/TransferWatch`: no automatic run for 4 h, items stuck > 24 h, both
notified daily, checked after background work only); diagnostic report
(`health/DiagnosticReport`, copied from Settings → About, no secrets, names or
item texts); idle runs skip Bring! (`Transfer.targetListUuid`) and quiet
automatic runs are not logged (`State.lastAutomatic` is the sign of life);
actions pinned by SHA, Dependabot.

## Architecture

Single module `:app`, package `io.github.kimlca.assistanttobring`.

| Package | Contents |
|---|---|
| `core/` | `Secret`, `SecretStore`, `KeystoreAesGcm`, `AccessToken`, `AtomicFiles` |
| `keep/` | gpsoauth port (`auth/`), Keep API `notes/v1/changes` (`api/`), `KeepInbox` (sync, merge, clear), `KeepSetup` |
| `alexa/` | Amazon sign-in and device registration (`auth/`), lists API v2 (`api/`), `AlexaInbox`, `AlexaSetup` |
| `bring/` | sign-in and refresh (`auth/`), `BringApi`, catalog + `BringItemMapper`, `BringTarget`, `BringSetup` |
| `sync/` | `Transfer` (one run), `TransferJournal`, `TransferSettings`, `TransferWorker` (unique work `transfer`, 15 min) |
| `health/` | `ConnectionAlerts`, `ConnectionCheck`, `SystemAlertNotifier`, `ConnectionCheckWorker` (`connection-check`, 6 h), `TransferWatch`, `BackgroundHealth`, `DiagnosticReport` |
| `update/` | `UpdateClient` (GitHub releases), `UpdateManager` (verify, PackageInstaller), `UpdateInstallReceiver`, `UpdateCheckWorker` (`update-check`, 1 day) |
| `ui/` | `MainActivity` with tabs Overview (`home/`), Connections (`home/` + one section per service), Settings; `common/WebLoginScreen` |

### Protocol notes

- **Keep:** WebView on `accounts.google.com/EmbeddedSetup`, cookie
  `oauth_token` → master token `aas_et/…` → access token (app
  `com.google.android.keep`, client_sig `38918a453d07199354f8b19af05ec6562ced5788`).
  `android.clients.google.com` checks the TLS fingerprint, hence the raw
  `TlsSocketAuthTransport` (no ALPN, session tickets, own HTTP/1.1).
  Merge rules as gkeepapi. Check off/delete: send the raw node back with
  `checked`/`timestamps.deleted`; confirmed only if Keep echoes it.
- **Alexa:** sign-in on `amazon.com/ap/signin` with PKCE, register as device
  "AssistantToBring" (`A2IVLV5VM2W81`), cookies via `ap/exchangetoken/cookies`.
  Lists `www.amazon.de/alexashoppinglists/api/v2/…`; the shopping list type is
  `SHOP` or `SHOPPING_LIST`. Check off = `PUT …/items/{id}?version=` with
  status COMPLETE, delete = `DELETE …?version=`; a 4xx skips the item.
- **Bring!:** e-mail + password form, password never stored; `X-BRING-*`
  headers as bring-api. Items are added with an app-generated uuid that is
  journaled before sending. Catalog keys are de-CH, shown in the list's
  article language; the mapper only splits a text when the rest is an article.
- **Transfer journal:** key (source, item id), sources `keep`/`alexa` (never
  rename). PENDING (uuid stored before sending) → IN_BRING (read back) →
  CLEARED. An item already on Bring! with another spec stays open in the
  source. A failing source does not stop the other.
- **Alerts:** sign-in failures notify at once, others after 4 h; repeat after 23 h.
- **Update:** releases with asset `AssistantToBring-x.y.z.apk` and a GitHub
  `digest`; size + SHA-256, package, higher versionCode and same signing
  certificate are checked before installing.

### UI

Compose + Material 3. English by default (`res/values`), German if the phone
is German (`res/values-de`); every text needs both.

## Build

- Kotlin 2.5, Compose BOM 2026.12.00, AGP 9.5.3, Gradle 9.9.4, minSdk 29,
  compileSdk 37.2, targetSdk 37, JDK 17+.
- `./gradlew testDebugUnitTest lintDebug assembleRelease` (215 JVM tests, lint clean).
- Configuration cache is off (Compose compiler breaks the release mapping).
- Cloud container: no emulator; the GitHub Actions API is blocked. If Maven
  Central answers 429, redirect it to
  `https://maven-central.storage-download.googleapis.com/maven2/` with an init
  script in `~/.gradle/init.d/` (outside the repo).

## Release and signing

1. `bring.versionCode` +1 and `bring.versionName` in `gradle.properties`.
2. CHANGELOG: `## [Unreleased]` → `## [x.y.z]`, add a new `## [Unreleased]`.
3. `.release-request.json`: `enabled`, `version`, `prerelease`, unique `request_id`.
4. Merge to `main` → `release.yml` tests, builds, signs (secrets
   `SIGNING_KEY_BASE64`, `SIGNING_PASSWORD`), verifies and publishes
   `AssistantToBring-x.y.z.apk` as release `vx.y.z`.

- Current version: 0.5.0 (versionCode 6), prerelease.
- Signing certificate SHA-256:
  `51:AF:1C:DF:68:BC:CC:A3:78:D7:3D:5F:CD:71:7A:10:B0:1C:D7:8A:89:21:1D:37:0E:D6:DA:0A:C2:4C:CD:52`.
  Check every release APK against it.
- The phone has the release-signed app; debug builds from a container have
  another key and do not install over it. Test builds come from the release
  workflow.
