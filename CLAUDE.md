# AssistantToBring – project context

Private Android app that moves new items from voice assistants to **Bring!**:

- from a **Google Keep** list that **Gemini** fills by voice, and
- from the **Amazon Alexa shopping list**.

An item is deleted in the source **only after Bring! has confirmed it**. If in doubt, stop rather than delete. No item may be lost.

Everything runs on the phone. There is no server, no analytics and no crash reporting.

The repo was called `KeepToBring` until 2026-12-12. GitHub redirects the old name.

## Working with the user (important)

- **Chat in German.** Code, comments, README, CHANGELOG, release notes and the GitHub description are in **English**. The plans in `docs/` are still in German, from before the switch; write new docs in English.
- The user has **no PC**: only the phone, plus GitHub in the phone browser.
  - Every setup and every sign-in must work **inside the app**.
  - Never suggest console tools, adb or desktop steps.
  - Anything that needs the real device or the real API needs a visible result in the app.
- Device tests: the user installs an APK, tests, and reports back with screenshots.
  - Hand out test APKs **one step at a time** (K1, K2, A1, …). Say exactly what to tap and what to check.
- **Releases only when the user explicitly asks.** Without that: no version bump, no change to `.release-request.json`, no merge to `main`. Work happens on a feature branch (currently `claude/dazzling-heisenberg-u5116p`; it contains all of `claude/zealous-galileo-g5isem`).
- Same conventions as the user's repos `kimlca/WearIntercomUnlock` and `kimlca/GalaxyTimerSync`: release workflow, secret names, CLAUDE.md style.

## Security rules (non-negotiable)

- **Credentials never go into the repo, the log, the chat or issues.** Tokens are entered only inside the app.
- Secrets live only in `SecretStore`:
  - AES-256-GCM with an Android Keystore key (StrongBox if available)
  - one file per name under `noBackupFilesDir/secrets`
  - the name is bound in as AAD
  - files are written atomically
- Backups and device transfer are excluded (`allowBackup=false`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`).
- Never log tokens, cookies or response bodies, not even in debug builds.
  - Exception messages must not contain secrets; use error classes such as `BadAuthentication`.
  - `Secret.toString()` prints `Secret(***)`.
  - R8 strips `Log.v`/`Log.d` from release builds (`app/proguard-rules.pro`).
- The Google master token (`aas_et/…`) grants full account access. Treat it accordingly.
- Never commit signing keys. `signing/`, `*.jks`, `*.keystore` and `keystore.properties` are in `.gitignore`.

## Status (2026-12-13)

| Step | Contents | Status |
|---|---|---|
| Setup | Kotlin, Compose, Gradle KTS | done |
| Secrets | `Secret`, `SecretStore`, `KeystoreAesGcm` | done; `KeystoreSecretStoreTest` (androidTest) never run, no device attached |
| **K1** | Keep sign-in: own gpsoauth port, Google sign-in inside the app | **passed on the device** (23 lists read) |
| **K2** | Local Keep copy, incremental sync, choice of the inbox list, preview | **passed on the device** with v0.1.0 (2026-12-13) |
| **A1** | Alexa: Amazon sign-in inside the app, choose list, preview | **passed on the device** with v0.1.0 (2 lists, 31 completed items read); built-in list type is `SHOP`, mapped after v0.2.0 |
| Rename | AssistantToBring, signed releases, English/German UI | done |
| **B** | Bring!: sign-in (password not stored), choose target list, test item with catalog matching | sign-in, 10 lists, target list and de-DE catalog (366 articles) **work on the device** with v0.1.0; test item not yet tried |
| **S** | Transfer with a journal for both sources, button "Transfer now", no deletion | **passed on the device** with v0.2.0 (2026-12-13): Keep "Wurst" and "Wasser" transferred, second run "nothing new" |
| **N** | Connection alerts: background check every 6 h (WorkManager), Android notification on a broken connection, repeated daily (user request 2026-12-13) | built, JVM tests green (172), in prerelease 0.3.0, **device test pending** |
| **K3 / A3** | Check off (default) or delete in Keep or Alexa after Bring! confirmed; choice on the transfer card | built after 0.3.0 (user: more important than N), JVM tests green (192), **device test pending** |
| **W** | Automatic transfer every 15 minutes (WorkManager unique periodic work `transfer`), switch in Settings, off by default | built after 0.3.0, **device test pending** |
| **U** | In-app update from GitHub releases (check daily, notification, download, SHA-256 + size + signing cert check, PackageInstaller) | built after 0.3.0, JVM tests green (203), **device test pending; needs the repo public** |
| UI | Three tabs: Overview / Connections / Settings | built after 0.3.0, **device test pending** |
| License | GPL-3.0-or-later (`LICENSE`), MIT notices in `THIRD_PARTY_NOTICES.md` | done |

The release-signed, R8-minified APK v0.1.0 runs on the device: Google sign-in through `WebLoginScreen` and the Keep preview (K1 again, K2) work. The user reported "works so far" without details on how Gemini phrases items; ask when the sync (S) needs it.

The user chose the order: first Alexa (A1), then Bring! (B). Details are in `docs/keep-integration-plan.md`, `docs/alexa-integration-plan.md` (German) and `docs/bring-integration-plan.md` (English).

## Architecture

Single module `:app`, package `io.github.kimlca.assistanttobring`.

| Package | Contents |
|---|---|
| `core/` | `AccessToken` + `AccessTokenSource` (shared by Keep and Bring!), `Secret` (value class, hides itself), `SecretStore` (`Read.Missing/Present/Unreadable`, names `[a-z][a-z0-9_]{0,63}`), `KeystoreAesGcm` (alias `assistanttobring.secrets.v1`), `AeadCipher`, `AtomicFiles` |
| `keep/auth/` | gpsoauth port: `GoogleAuthClient` (`exchangeToken`, `keepAccessToken`), `AuthProtocol`, `Http11`, `TlsSocketAuthTransport`, `AndroidTls`, `KeepAccountStore`, `KeepTokenProvider`, `EmbeddedLogin`, `KeepAuthException` |
| `keep/api/` | `KeepApi` (`POST https://www.googleapis.com/notes/v1/changes`), `KeepNodes` |
| `keep/` | `KeepInbox` (incremental sync and merge, list choice, overview), `KeepState`/`KeepStateStore` (`noBackupFilesDir/keep_state.json`), `KeepSetup` (connect, refresh, sign out) |
| `alexa/auth/` | `AmazonLogin` (device identity, PKCE, sign-in URL), `AmazonAuthClient` (register, cookies, csrf), `CookieJar`, `AlexaAccountStore`, `AlexaSessionProvider`, `AmazonAuthException` |
| `alexa/api/` | `AlexaListsApi` (lists, items) |
| `alexa/` | `AlexaInbox` (`alexa_state.json`), `AlexaSetup` |
| `bring/auth/` | `BringAuthClient` (login, refresh), `BringAccountStore` (account IDs, refresh + access token; never the password), `BringTokenProvider` |
| `bring/api/` | `BringApi` (lists, list items, add, user settings, user) |
| `bring/` | `BringCatalog` + `BringLocales` (article dictionaries), `BringItemMapper` (text → catalog key + spec), `BringTarget` (`bring_state.json`), `BringSetup` |
| `sync/` | `Transfer` (one run: read sources → journal PENDING → send → read back → IN_BRING → clear in source → CLEARED), `TransferJournal` (`transfer_journal.json`: entries + last 20 runs), `TransferSettings` (`transfer_settings.json`: `ClearMode` OFF/CHECK/DELETE, default CHECK; `automatic`, default off), `TransferWorker` (W), `Failure` (error kinds, never secrets), `KeepTransferSource`/`AlexaTransferSource`, `BringDestination` (in `BringSetup`) |
| `health/` | `ConnectionAlerts` (rules + `connection_alerts.json`: open alerts, last check), `ConnectionCheck` (checks all three, maps errors with `Failure.of`), `SystemAlertNotifier` (channel `connections`, one notification per service), `ConnectionCheckWorker` (unique periodic work `connection-check`, 6 h, needs network, scheduled in `AssistantToBringApp.onCreate`) |
| `update/` | `UpdateClient` (GitHub releases API, `Version`, `Release`, download with size + SHA-256 check), `UpdateManager` (`update_state.json`: prereleases on/off, last check, notified version; signing cert + versionCode check; PackageInstaller session), `UpdateInstallReceiver`, `UpdateCheckWorker` (unique periodic work `update-check`, 1 day) |
| `ui/` | `MainActivity` has a bottom bar with three tabs: `home/OverviewScreen` (transfer card, status line per connection, banners), `home/ConnectionsScreen` (segmented Keep/Alexa/Bring!, shows the existing sections), Settings (`sync/TransferOptions`, `health/ConnectionsSection`, `update/UpdatesSection`, `settings/AboutSection`). `common/WebLoginScreen` (WebView with host allowlist), `common/ListNames`, `setup/` (Keep), `alexa/`, `bring/`, `theme/`. Notifications open a tab via `MainActivity.EXTRA_OPEN` (activity is `singleTop`) |
| root | `AssistantToBringApp` (holds `AppContainer`), `AppContainer` (wiring, one OkHttp client with a 60 s call timeout), `MainActivity` |

### Google Keep (port of gpsoauth and gkeepapi)

**Sign-in:**
1. The WebView opens `accounts.google.com/EmbeddedSetup`.
2. After the login, the app reads the cookie `oauth_token` (`oauth2_4/…`) from `CookieManager`.
3. It reads the email via JS (`#profileIdentifier`). If that fails, it asks the user.
4. Afterwards it deletes the cookies.

**Token chain:**
1. `exchange_token`: `oauth2_4` → master token `aas_et/…`.
2. `perform_oauth` → access token for Keep.
   - Scopes: `memento` and `reminders`.
   - App: `com.google.android.keep`.
   - client_sig: `38918a453d07199354f8b19af05ec6562ced5788`.
   - A 5-minute margin before expiry.

**TLS quirk:** `android.clients.google.com` rejects with `BadAuthentication` depending on the TLS fingerprint. That is why `TlsSocketAuthTransport` is a raw TLS socket:
- no ALPN
- session tickets on (`SSLSockets`)
- explicit SNI
- endpoint identification "HTTPS"
- its own minimal HTTP/1.1 client

**Merge rules (as in gkeepapi):**
- A node without `parentId` is deleted.
- Epoch timestamps mean "unset".
- Items are sorted by `sortValue`, descending; indented children go under their parent.

**State:** stored only after a complete sync. The state is reset when the account changes and on `forceFullResync`.

**Fallback in the UI:** paste a token manually under "Advanced".

### Amazon Alexa (port of alexa-cookie2 / alexa-remote 8.2.0)

**Sign-in:**
1. The WebView opens `https://www.amazon.com/ap/signin` (OpenID + OAuth, PKCE, client id `device:<deviceId>`).
   - The page language follows the phone: `de_DE` on a German phone, otherwise `en_US`.
2. The return goes to `/ap/maplanding` and carries an authorization code.
3. `POST api.amazon.com/auth/register` → refresh token.
   - The app registers as the device "AssistantToBring", device type `A2IVLV5VM2W81`.
4. The marketplace comes from `GET alexa.amazon.com/api/users/me` (default `amazon.de`).

**Session:**
- `POST www.amazon.de/ap/exchangetoken/cookies` turns the refresh token into cookies.
- The csrf cookie comes from paths on `alexa.amazon.de`.
- A session is valid for at most 3 days.

**Lists (v2):**
- `www.amazon.de/alexashoppinglists/api/v2/lists/fetch`
- `/lists/{id}/items/fetch?limit=100`
- A 401, 403 or 3xx invalidates the session and retries once.
- Deleting needs the item's `version` (not built yet).
- On the device (amazon.de) the built-in shopping list has `listType` `SHOP` (seen with v0.2.0), not `SHOPPING_LIST`; both count as the shopping list (`AlexaNodes.isShopping`). Unknown types still show their raw value.

**Storage:** the device identity (`alexa_device`) survives sign-out. Fully invalidating the access needs deregistering the device in the Amazon account.

### Bring! (port of bring-api 1.1.2)

**Sign-in:** e-mail + password in a form in the app (Bring! has no embeddable login page). `POST api.getbring.com/rest/v2/bringauth` (form) → `uuid`, `publicUuid`, `bringListUUID`, access + refresh token. The password is wrapped in `Secret`, sent once and never stored. Refresh: `POST v2/bringauth/token` (`grant_type=refresh_token`); 401 or 400 `invalid_grant` → `RefreshRefused`, tokens are dropped, the UI asks for the password again.

**Headers:** `X-BRING-API-KEY` (public app key), `X-BRING-CLIENT: android`, `X-BRING-APPLICATION: bring`, `X-BRING-COUNTRY: DE`, `X-BRING-USER-UUID`, `X-BRING-PUBLIC-USER-UUID`, `Authorization: Bearer`.

**Lists:** `GET bringusers/{uuid}/lists`, `GET v2/bringlists/{listUuid}` (`items.purchase[]`), add with `PUT v2/bringlists/{listUuid}/items` (`changes[]` with `itemId`, `spec`, app-generated `uuid`, `operation: TO_PURCHASE`). The uuid is meant to be journaled before sending in step S, so a repeated call hits the same entry.

**Catalog:** catalog keys are de-CH (`Rahm`); lists show them in their `listArticleLanguage` (from `bringusersettings/{uuid}`, else `userLocale`). Dictionaries come from `web.getbring.com/locale/articles.<locale>.json`, cached 30 days in `noBackupFilesDir/bring_articles`; failure is not an error (text goes unchanged). The mapper only splits a text (leading/trailing quantity, comma, parenthesis) when the rest is a catalog article.

No target list is preselected on purpose, so a test item cannot land on the main list by accident.

### UI and language

- Compose and Material 3. The start screen has one card per source.
- **English by default, German if the phone is German.**
  - `res/values/strings.xml` is English, `res/values-de/strings.xml` German.
  - Every new text needs both languages.
  - `generateLocaleConfig` with `res/resources.properties` (`unqualifiedResLocale=en-US`), and `localeFilters` limited to `en` and `de`.
- Error classes and technical identifiers stay English in both languages.

## Build and environment

- Kotlin 2.5, Compose BOM 2026.12.00, AGP 9.5.3 (built-in Kotlin), Gradle 9.9.4, version catalog.
  - minSdk 29, compileSdk 37.2, targetSdk 37, JDK 17+ (CI uses 21).
- Libraries: OkHttp 5.5.1 (MockWebServer in tests), kotlinx-serialization-json 1.13.0 (`JsonElement` only, no plugin), coroutines 1.11.0, lifecycle 2.11.1, WorkManager 2.12.0.
- The configuration cache is **off**: the Compose compiler plugin breaks `produceReleaseComposeMapping`.
- Commands: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease` (203 JVM tests, lint clean as of the redesign/update commit).
- In the cloud container:
  - **No emulator** (no KVM).
  - **Maven Central may answer HTTP 429.** Workaround outside the repo, as the file `~/.gradle/init.d/central-mirror.gradle.kts`:
    ```kotlin
    val mirror = "https://maven-central.storage-download.googleapis.com/maven2/"
    fun RepositoryHandler.redirect() = withType(MavenArtifactRepository::class.java).configureEach {
        if (url.toString().startsWith("https://repo.maven.apache.org/maven2")) setUrl(mirror)
    }
    beforeSettings {
        pluginManagement.repositories.redirect()
        dependencyResolutionManagement.repositories.redirect()
    }
    ```
  - The GitHub Actions API (secrets, runs) is blocked by the session proxy. Workflow results and secrets can only be checked by the user.

## Release and signing

- Version: `bring.versionCode` / `bring.versionName` in `gradle.properties`. Currently 4 / 0.3.0. **v0.1.0 published as a prerelease on 2026-12-13** (signed, certificate SHA-256 checked against the one below) for the device tests K2, A1 and B; **v0.2.0 published as a prerelease on 2026-12-13** (signed, certificate checked) for the device test S; the connection alerts (N) came after it; **v0.3.0 published as a prerelease on 2026-12-13** (signed, certificate checked) for the device test N.
- `verify.yml` runs on every push without secrets: tests, lint, unsigned release build.
- `release.yml` triggers on a push to `main` that changes `.release-request.json`:
  - It tests, builds, signs, checks with `apksigner`, and publishes `AssistantToBring-x.y.z.apk` as release `vx.y.z`.
  - The release notes are the `## [x.y.z]` section of `CHANGELOG.md` (English).
- Steps for a release:
  1. versionCode +1, set versionName.
  2. Rename `## [Unreleased]` in the changelog to `## [x.y.z]` and add a new `## [Unreleased]`.
  3. Set `.release-request.json` (`enabled`, `version`, `prerelease`, unique `request_id`).
  4. Merge to `main`.
- Signing key:
  - EC P-256 in `signing/release.jks`, alias `release`; store password and key password are identical.
  - Certificate SHA-256: `51:AF:1C:DF:68:BC:CC:A3:78:D7:3D:5F:CD:71:7A:10:B0:1C:D7:8A:89:21:1D:37:0E:D6:DA:0A:C2:4C:CD:52`.
  - Repository secrets: `SIGNING_KEY_BASE64` and `SIGNING_PASSWORD`. The user got both values as a file on 2026-12-12 and keeps the only copy. They are set on GitHub: the v0.1.0 release was signed with them.
  - Whether `verify.yml` passed on GitHub has not been checked either; the session cannot read workflow runs.
  - Without them, `assembleRelease` stays unsigned.
- **Consequence for device tests:** the APK on the user's phone is signed with the release key. A debug APK from a new container has a different key and does **not** install over it; the user would have to uninstall the app and lose their sign-ins.
  - Test builds should come from the release workflow (a prerelease, with the user's OK).
  - Never ask for the key in the chat.
  - The release key exists in no container.

### Transfer (S)

- Journal key: (source, item id); sources are named `keep` and `alexa` (never rename: part of the key).
- An entry is stored as `PENDING` with its Bring! uuid **before** sending; a retry reuses the uuid. After sending, the Bring! list is read back: found by uuid or itemId → `IN_BRING`. Not found → stays `PENDING` ("unconfirmed").
- Before sending, an item whose itemId is already on the Bring! list becomes `IN_BRING` without sending (counted "already on the list"), so an existing spec on Bring! is never overwritten.
- The same article from both sources in one run is sent once; both entries share the uuid.
- An entry is forgotten when its item left a completely read source (checked off, deleted, other list chosen). An edited text or spec, or another Bring! list, makes the item new.
- A failing source is recorded per source; the other still runs. A Bring! failure leaves everything `PENDING`.
- `Transfer.run()` is `@Synchronized`; `TransferWorker` is unique periodic work (`transfer`, 15 min, needs network), scheduled from the switch and on app start if on.

### Checking off / deleting in the source (K3 / A3)

- Step 6 of a run, only if Bring! was reached: every journal entry `IN_BRING` (or `CLEARED` but still open) whose item is in this run's fresh read with the same list, text and spec, and whose Bring! list is the current one, goes to `TransferSource.clear`. Confirmed ids become `CLEARED`; the entry is forgotten once a complete read no longer has the item open. Refused or unreachable: stays `IN_BRING`, retried next run, never sent again.
- Already on the Bring! list with another non-empty spec: `clearable = false`, the item stays open in the source (counted "kept").
- Keep (`KeepInbox.clear`): incremental sync first, then for unchanged open entries send the raw node back (as gkeepapi): CHECK = `checked: true` + `timestamps.updated`/`userEdited`; DELETE = `timestamps.deleted`; `baseVersion` and all other fields kept. Confirmed only if Keep's answer echoes the node as checked/gone. No echo or `forceFullResync`: confirm nothing, store version null → next refresh is a full read starting empty.
- Alexa (`AlexaInbox.clear`, as alexa-remote 8.2): CHECK = `PUT …/lists/{id}/items/{itemId}?version=` with `itemAttributesToUpdate` itemName + itemStatus COMPLETE; DELETE = `DELETE …?version=`. A 4xx for one item (edited, gone) skips it; other errors stop after storing what was confirmed. The local copy is updated, no re-read.

### Connection alerts (N)

- The background check only reads (Keep sync, Alexa lists, Bring! lists); it never transfers or deletes.
- Sign-in no longer accepted (`Failure.Kind.SIGN_IN`, or an account in `NeedsLogin`): notify at once. Other kinds: only once the problem has lasted 4 h, i.e. from the second 6-hourly check. Repeat after 23 h while it lasts; a switch to SIGN_IN notifies at once.
- In-app actions never post (the cards show their errors); successful connect/refresh/test item/transfer and sign-out clear the alert (`ConnectionCheck.working`).
- Notification texts name the service, the time and the failure kind only. `Failure.detail` is never a secret (class name or field name).
- `POST_NOTIFICATIONS` is requested from the card "Connection alerts"; it also has "Check now" (runs the background check, notifications included) and "Test notification" for the device test.

## Next step: device test of K3 / A3, W, U and the new layout

- Needs a prerelease (0.4.0) with the user's OK. Test checking off with a separate Keep test list first, as the plans say, then the real lists, then the 15-minute switch.
- The in-app update (U) can only be tested from 0.4.0 to a later version, and only once the repository is public (a private repo answers 404, shown as "repository may not be public").
- Still open on the device: the connection alerts (N, in v0.3.0) and the Bring! test item.

## In-app update (U)

- Source: `GET api.github.com/repos/kimlca/AssistantToBring/releases?per_page=20`, no token. Drafts, releases without the asset `AssistantToBring-x.y.z.apk`, without `https` URL, size or `digest` (`sha256:…`) are skipped. Prereleases count unless switched off (default on, as all test builds are prereleases).
- Download to `cacheDir/updates`, `.part` file, size and SHA-256 must match GitHub's; then `getPackageArchiveInfo`: same package, higher versionCode, same signing certificate as the installed app. Anything else is `UpdateException.Mismatch` and nothing is installed.
- Install: `PackageInstaller` session (`USER_ACTION_NOT_REQUIRED` on Android 12+), result via the non-exported `UpdateInstallReceiver`; Android's confirmation is started from `STATUS_PENDING_USER_ACTION`. Needs "Install unknown apps" for the app (button opens the Android setting).
- The background check notifies once per version (channel `updates`, opens Settings).

## Public repository

- The user wants to make the repo public (2026-12-13). Audit done: no secrets, keys or personal data in any commit of any branch; authors are the user's noreply address and Claude. Keep it that way: test data stays made up.
