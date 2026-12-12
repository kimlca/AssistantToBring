# AssistantToBring

Android app that moves new items from voice assistants to **Bring!**: from a
Google Keep shopping list (filled by Gemini) and from the Amazon Alexa
shopping list. Background: since Google shut down the Assistant integration
for third-party lists on 2023-06-20, Bring! can no longer be filled by voice
through Google. Gemini still writes to Google Keep and Alexa to its own list,
and this app moves the items from there to Bring!.

Everything runs on the phone; there is no server.

```
Gemini ──► Google Keep list ("inbox") ──┐
                                        ├──► AssistantToBring ──► Bring! list
Alexa ───► Alexa shopping list ─────────┘           │
   ▲                                                │
   └──── delete item ◄──────────────────────────────┘  (only after Bring! confirmed it)
```

The app is in English, or in German when the phone is set to German. On
Android 13 and later the language can also be chosen per app in the system
settings.

## Status

| Step | Contents | Status |
|---|---|---|
| 1 | Project setup (Kotlin, Gradle KTS, Compose) | done |
| 2 | `Secret` + `SecretStore`: credentials encrypted with AES-256-GCM using an Android Keystore key | done (JVM tests); Keystore test on a device pending |
| 3 | Keep sign-in (own port of gpsoauth) with Google sign-in inside the app | done, **K1 passed on the device** (23 lists read) |
| 4 | Local Keep copy with incremental sync, choice of the inbox list, preview of the items that would be moved | built, JVM tests green; **K2: device test pending** |
| 5 | Alexa shopping list as a second source ([plan](docs/alexa-integration-plan.md)): Amazon sign-in in the app, choose list, preview | built, JVM tests green; **A1: device test pending** |
| 6 | Rename to AssistantToBring, signed releases, English/German UI | done |
| – | Keep integration plan: [docs/keep-integration-plan.md](docs/keep-integration-plan.md) | under discussion |

## Connect Keep (K1)

Everything on the phone, no PC needed:

1. Tap **"Sign in with Google"** in the app. Google's own sign-in page
   (`accounts.google.com/EmbeddedSetup`) opens inside the app.
2. Sign in with the Google account that holds the Keep list and agree.
3. The app detects the successful sign-in, closes the page and exchanges the
   one-time token for lasting access. It then shows how many Keep lists it
   sees, and which.

The app never sees the password, only the cookie `oauth_token` that Google
sets after the sign-in. Afterwards it deletes all cookies of the sign-in page.

Then choose the list Gemini writes to under **Inbox list**. The app shows its
open items exactly as they are stored in Keep. Nothing is moved or deleted
yet (K2: read only).

Fallback under "Advanced": paste a token manually (`oauth2_4/…` or
`aas_et/…`). If something goes wrong, the app shows the error class (e.g.
`BadAuthentication`). That is enough for a diagnosis. Never enter or share
tokens anywhere else.

## Connect Alexa (A1)

1. Tap "Sign in with Amazon" under **Amazon Alexa** in the app. Amazon's own
   sign-in page opens (including a two-factor code, if enabled).
2. After the sign-in the app closes the page itself, registers with Amazon as
   the device "AssistantToBring" and reads the Alexa lists.
3. Choose the list under **Alexa list** (usually the "Shopping list"). The app
   shows its active items. Nothing is moved or deleted yet.

Signing out in the app deletes the access on the phone. It becomes fully
invalid when you deregister "AssistantToBring" in your Amazon account under
*Content and Devices → Devices*.

## Technology

| | |
|---|---|
| Language / UI | Kotlin 2.5, Jetpack Compose (BOM 2026.12.00), Material 3 |
| Build | Gradle 9.9.4 (wrapper), Android Gradle Plugin 9.5.3, Kotlin DSL, version catalog (`gradle/libs.versions.toml`) |
| minSdk | **29 (Android 10)**: the Gemini app itself requires Android 10, so the voice workflow does not exist below that. |
| compileSdk / targetSdk | 37.2 / 37 (Android 17): the current AndroidX libraries require compileSdk ≥ 37.1. |
| Languages | English (`res/values`, default) and German (`res/values-de`) |

## Building

Requirements: JDK 17 or newer and an Android SDK with `platforms;android-37.2`.
Put the SDK path in `local.properties` (`sdk.dir=…`); the file is not
committed.

```bash
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug
./gradlew assembleRelease    # minified (R8); signed only with the release key (see Release)
./gradlew testDebugUnitTest  # unit tests on the JVM
./gradlew connectedDebugAndroidTest  # tests against the real Keystore, needs a phone over USB
```

The Gradle configuration cache is off because the release build otherwise
fails on the Compose compiler plugin 2.5.0 (see `gradle.properties`).

## Release

GitHub Actions builds releases and signs them with a fixed key. Only then
does Android install an update over the existing app without deleting it
(and its sign-ins).

1. Increase `bring.versionCode` (+1) and `bring.versionName` in `gradle.properties`.
2. `CHANGELOG.md`: rename `## [Unreleased]` to `## [x.y.z]` and add a new,
   empty `## [Unreleased]` section. That section becomes the release notes
   (in English).
3. Set `.release-request.json` (`enabled`, `version`, `prerelease`, unique `request_id`).
4. Merge to `main` → `.github/workflows/release.yml` tests, builds, signs,
   verifies with `apksigner` and publishes `AssistantToBring-x.y.z.apk` as release `vx.y.z`.

`verify.yml` runs on every push without secrets (tests, lint, unsigned release build).

### Signing

- EC key (P-256) in `signing/release.jks`, alias `release`, store and key
  password identical. `signing/` is in `.gitignore` and is never committed.
- Repository secrets: `SIGNING_KEY_BASE64` (keystore as Base64) and `SIGNING_PASSWORD`.
- **The key must never change.** If it is lost: uninstall the app, install it
  again, connect Keep and Alexa again.

## Working rules

- Development happens on feature branches, never directly on `main`.
- Releases only when explicitly requested (see Release).
- README, repository description and release notes are in English.
- **Credentials never go into the repo or the log.** The Google master token
  grants full account access. It is stored on the device only, encrypted with
  an Android Keystore key, and is excluded from backups and device transfer
  (`res/xml/data_extraction_rules.xml`).

## Note

The Keep, Alexa and Bring! integrations use **unofficial** APIs. They can
break at any time without warning. The app is therefore built so that an
error becomes visible and no item is lost.
