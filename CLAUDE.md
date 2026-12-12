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
- **Releases only when the user explicitly asks.** Without that: no version bump, no change to `.release-request.json`, no merge to `main`. Work happens on a feature branch (currently `claude/zealous-galileo-g5isem`).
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

## Status (2026-12-12)

| Step | Contents | Status |
|---|---|---|
| Setup | Kotlin, Compose, Gradle KTS | done |
| Secrets | `Secret`, `SecretStore`, `KeystoreAesGcm` | done; `KeystoreSecretStoreTest` (androidTest) never run, no device attached |
| **K1** | Keep sign-in: own gpsoauth port, Google sign-in inside the app | **passed on the device** (23 lists read) |
| **K2** | Local Keep copy, incremental sync, choice of the inbox list, preview | built, JVM tests green, **device test pending** |
| **A1** | Alexa: Amazon sign-in inside the app, choose list, preview | built, JVM tests green, **device test pending** |
| Rename | AssistantToBring, signed releases, English/German UI | done |
| B | Bring! integration: sign-in, choose list, add items | next |
| S | Sync with a journal for both sources, no deletion yet | open |
| K3 / A3 | Delete in Keep or Alexa after Bring! confirmed | open |
| W | Automatic run every 15 minutes (WorkManager) | open |

Since the rename, the release-signed APK (R8-minified) has **not yet been confirmed on a device**. Earlier device tests used debug builds. The Google sign-in now runs through the shared `WebLoginScreen` and should be checked again.

The user chose the order: first Alexa (A1), then Bring! (B). Details are in `docs/keep-integration-plan.md` and `docs/alexa-integration-plan.md` (German).

## Architecture

Single module `:app`, package `io.github.kimlca.assistanttobring`.

| Package | Contents |
|---|---|
| `core/` | `Secret` (value class, hides itself), `SecretStore` (`Read.Missing/Present/Unreadable`, names `[a-z][a-z0-9_]{0,63}`), `KeystoreAesGcm` (alias `assistanttobring.secrets.v1`), `AeadCipher`, `AtomicFiles` |
| `keep/auth/` | gpsoauth port: `GoogleAuthClient` (`exchangeToken`, `keepAccessToken`), `AuthProtocol`, `Http11`, `TlsSocketAuthTransport`, `AndroidTls`, `KeepAccountStore`, `KeepTokenProvider`, `EmbeddedLogin`, `KeepAuthException` |
| `keep/api/` | `KeepApi` (`POST https://www.googleapis.com/notes/v1/changes`), `KeepNodes` |
| `keep/` | `KeepInbox` (incremental sync and merge, list choice, overview), `KeepState`/`KeepStateStore` (`noBackupFilesDir/keep_state.json`), `KeepSetup` (connect, refresh, sign out) |
| `alexa/auth/` | `AmazonLogin` (device identity, PKCE, sign-in URL), `AmazonAuthClient` (register, cookies, csrf), `CookieJar`, `AlexaAccountStore`, `AlexaSessionProvider`, `AmazonAuthException` |
| `alexa/api/` | `AlexaListsApi` (lists, items) |
| `alexa/` | `AlexaInbox` (`alexa_state.json`), `AlexaSetup` |
| `ui/` | `common/WebLoginScreen` (WebView with host allowlist, external links open in the browser), `setup/` (Keep), `alexa/`, `theme/` |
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

**Storage:** the device identity (`alexa_device`) survives sign-out. Fully invalidating the access needs deregistering the device in the Amazon account.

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
- Libraries: OkHttp 5.5.1 (MockWebServer in tests), kotlinx-serialization-json 1.13.0 (`JsonElement` only, no plugin), coroutines 1.11.0, lifecycle 2.11.1.
- The configuration cache is **off**: the Compose compiler plugin breaks `produceReleaseComposeMapping`.
- Commands: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease` (116 JVM tests, lint clean as of 5d00ce8).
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

- Version: `bring.versionCode` / `bring.versionName` in `gradle.properties`. Currently 1 / 0.1.0, never released.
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
  - Repository secrets: `SIGNING_KEY_BASE64` and `SIGNING_PASSWORD`. The user got both values as a file on 2026-12-12 and keeps the only copy. Whether they are set on GitHub is not confirmed yet.
  - Whether `verify.yml` passed on GitHub has not been checked either; the session cannot read workflow runs.
  - Without them, `assembleRelease` stays unsigned.
- **Consequence for device tests:** the APK on the user's phone is signed with the release key. A debug APK from a new container has a different key and does **not** install over it; the user would have to uninstall the app and lose their sign-ins.
  - Test builds should come from the release workflow (a prerelease, with the user's OK).
  - Never ask for the key in the chat.
  - The release key exists in no container.

## Next step: Bring! (B)

- Bring! has no official API. Use the unofficial web/app API that common open-source clients (e.g. the Home Assistant integration) use:
  - login with email and password → access token, refresh token, user UUID
  - list choice
  - adding an item (name plus specification)
- The sign-in must happen in the app. The password is used only for the login and is never stored; only tokens go into `SecretStore`.
- Then S: a journal per item (read in source → added in Bring! confirmed → deleted in source), so that a crash at any point loses nothing and duplicates nothing.
- Check against the K2/A1 preview how Gemini and Alexa phrase items: quantities in the text, one line per item, and so on.
