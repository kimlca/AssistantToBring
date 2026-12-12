# AssistantToBring

Android-App, die neue Einträge aus Sprachassistenten nach **Bring!** überträgt:
aus einer Google-Keep-Einkaufsliste (befüllt von Gemini) und aus der
Amazon-Alexa-Einkaufsliste. Hintergrund: Seit Google am 20.06.2023 die
Assistant-Anbindung für Drittanbieter-Listen eingestellt hat, lässt sich Bring!
nicht mehr per Sprache befüllen. Gemini schreibt aber weiterhin in Google Keep,
Alexa in ihre eigene Liste, und diese App verschiebt die Einträge von dort nach
Bring!.

Alles läuft auf dem Handy, es gibt keinen Server.

```
Gemini ──► Google-Keep-Liste ("Posteingang") ──► AssistantToBring ──► Bring!-Liste
                         ▲                              │
                         └──── Eintrag löschen ◄────────┘  (erst nach Bestätigung durch Bring!)
```

## Stand

| Schritt | Inhalt | Status |
|---|---|---|
| 1 | Projekt-Setup (Kotlin, Gradle KTS, Compose) | erledigt |
| 2 | `Secret` + `SecretStore`: Zugangsdaten AES-256-GCM-verschlüsselt mit Android-Keystore-Schlüssel | erledigt (JVM-Tests); Keystore-Test auf Gerät offen |
| 3 | Keep-Anmeldung (eigener Nachbau von gpsoauth) mit Google-Login direkt in der App | erledigt, **K1 auf dem Gerät bestanden** (23 Listen gelesen) |
| 5 | Alexa-Einkaufsliste als zweite Quelle ([Plan](docs/alexa-integration-plan.md)): Amazon-Anmeldung in der App, Liste wählen, Vorschau | gebaut, JVM-Tests grün; **A1: Test auf deinem Gerät offen** |
| 4 | Lokaler Keep-Stand mit inkrementellem Abgleich, Auswahl der Posteingangs-Liste, Vorschau der Einträge, die übertragen würden | gebaut, JVM-Tests grün; **K2: Test auf deinem Gerät offen** |
| – | Plan Keep-Anbindung: [docs/keep-integration-plan.md](docs/keep-integration-plan.md) | zur Abstimmung |

## Keep verbinden (K1)

Alles auf dem Handy, kein PC nötig:

1. In der App auf **„Mit Google anmelden“** tippen. Es öffnet sich Googles
   eigene Anmeldeseite (`accounts.google.com/EmbeddedSetup`) in der App.
2. Mit dem Google-Konto anmelden, in dem die Keep-Liste liegt, und zustimmen.
3. Die App erkennt die erfolgreiche Anmeldung selbst, schließt die Seite und
   tauscht das einmalige Token gegen einen dauerhaften Zugang. Danach zeigt sie,
   wie viele Keep-Listen sie sieht, und welche.

Die App bekommt dabei nie das Passwort zu sehen, nur das Cookie `oauth_token`,
das Google nach dem Login setzt. Danach löscht sie alle Cookies der
Anmeldeseite wieder.

Danach unter **Posteingangs-Liste** die Liste wählen, in die Gemini schreibt.
Die App zeigt deren offene Einträge genau so, wie sie in Keep stehen. Noch
wird nichts übertragen oder gelöscht (K2: nur lesen).

Ausweichweg unter „Erweitert“: ein Token von Hand einfügen (`oauth2_4/…` oder
`aas_et/…`). Geht etwas schief, steht die Fehlerklasse in der App
(z. B. `BadAuthentication`). Die genügt zur Diagnose. Tokens nirgends sonst
eingeben oder weitergeben.

## Alexa verbinden (A1)

1. In der App unter **Amazon Alexa** auf „Mit Amazon anmelden“ tippen. Amazons
   eigene Anmeldeseite öffnet sich (inklusive Zwei-Faktor-Code, falls aktiv).
2. Nach der Anmeldung schließt die App die Seite selbst, registriert sich bei
   Amazon als Gerät „AssistantToBring“ und liest die Alexa-Listen.
3. Unter **Alexa-Liste** die Liste wählen (normalerweise die „Einkaufsliste“).
   Die App zeigt ihre aktiven Einträge. Noch wird nichts übertragen oder gelöscht.

Abmelden in der App löscht den Zugang auf dem Handy. Ganz ungültig wird er,
wenn du „AssistantToBring“ in deinem Amazon-Konto unter *Inhalte und Geräte →
Geräte* abmeldest.

## Technik

| | |
|---|---|
| Sprache / UI | Kotlin 2.5, Jetpack Compose (BOM 2026.12.00), Material 3 |
| Build | Gradle 9.9.4 (Wrapper), Android Gradle Plugin 9.5.3, Kotlin DSL, Version Catalog (`gradle/libs.versions.toml`) |
| minSdk | **29 (Android 10)**: Die Gemini-App setzt selbst Android 10 voraus, darunter gibt es den Sprach-Workflow also nicht. |
| compileSdk / targetSdk | 37.2 / 37 (Android 17): Die aktuellen AndroidX-Bibliotheken verlangen compileSdk ≥ 37.1. |

## Bauen

Voraussetzungen: JDK 17 oder neuer und ein Android SDK mit `platforms;android-37.2`.
Den SDK-Pfad trägst du in `local.properties` ein (`sdk.dir=…`); die Datei wird
nicht eingecheckt.

```bash
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug
./gradlew assembleRelease    # minifiziert (R8); signiert nur mit Release-Schlüssel (siehe Release)
./gradlew testDebugUnitTest  # Unit-Tests auf der JVM
./gradlew connectedDebugAndroidTest  # Tests gegen den echten Keystore, Handy per USB nötig
```

Der Gradle-Konfigurations-Cache ist abgeschaltet, weil der Release-Build sonst
am Compose-Compiler-Plugin 2.5.0 scheitert (siehe `gradle.properties`).

## Release

Releases baut GitHub Actions, signiert mit einem festen Schlüssel. Nur so
installiert Android ein Update über die vorhandene App, ohne dass sie (samt
Anmeldungen) gelöscht werden muss.

1. `bring.versionCode` (+1) und `bring.versionName` in `gradle.properties` erhöhen.
2. `CHANGELOG.md`: `## [Unreleased]` in `## [x.y.z]` umbenennen und einen neuen,
   leeren `## [Unreleased]`-Abschnitt anlegen. Der Abschnitt wird zu den Release-Notes.
3. `.release-request.json` setzen (`enabled`, `version`, `prerelease`, eindeutige `request_id`).
4. Nach `main` mergen → `.github/workflows/release.yml` testet, baut, signiert,
   prüft mit `apksigner` und veröffentlicht `AssistantToBring-x.y.z.apk` als Release `vx.y.z`.

`verify.yml` läuft bei jedem Push ohne Secrets (Tests, Lint, unsignierter Release-Build).

### Signatur

- EC-Schlüssel (P-256) in `signing/release.jks`, Alias `release`, Store- und
  Key-Passwort gleich. `signing/` steht in `.gitignore` und wird nie eingecheckt.
- Repository-Secrets: `SIGNING_KEY_BASE64` (Keystore als Base64) und `SIGNING_PASSWORD`.
- **Der Schlüssel darf sich nie ändern.** Geht er verloren: App deinstallieren,
  neu installieren, Keep und Alexa neu verbinden.

## Arbeitsweise

- Entwickelt wird auf Feature-Branches, nie direkt auf `main`.
- Releases nur auf ausdrücklichen Wunsch (siehe Release).
- **Zugangsdaten gehören nie ins Repo oder ins Log.** Der Google-Master-Token
  gewährt vollen Kontozugriff. Er wird nur mit einem Android-Keystore-Schlüssel
  verschlüsselt auf dem Gerät gespeichert und ist von Backups und
  Geräteübertragung ausgeschlossen (`res/xml/data_extraction_rules.xml`).

## Hinweis

Die Keep-, Alexa- und Bring!-Anbindungen nutzen **inoffizielle** APIs.
Sie können jederzeit ohne Vorwarnung brechen. Die App ist deshalb so gebaut,
dass ein Fehler sichtbar wird und kein Eintrag verloren geht.
