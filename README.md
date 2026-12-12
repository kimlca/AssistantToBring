# KeepToBring

Android-App, die neue Einträge einer Google-Keep-Einkaufsliste nach **Bring!**
überträgt. Hintergrund: Seit Google am 20.06.2023 die Assistant-Anbindung für
Drittanbieter-Listen eingestellt hat, lässt sich Bring! nicht mehr per Sprache
befüllen. Gemini schreibt aber weiterhin in Google Keep, und diese App
verschiebt die Einträge von dort nach Bring!.

Alles läuft auf dem Handy, es gibt keinen Server.

```
Gemini ──► Google-Keep-Liste ("Posteingang") ──► KeepToBring ──► Bring!-Liste
                         ▲                              │
                         └──── Eintrag löschen ◄────────┘  (erst nach Bestätigung durch Bring!)
```

## Stand

| Schritt | Inhalt | Status |
|---|---|---|
| 1 | Projekt-Setup (Kotlin, Gradle KTS, Compose) | erledigt |
| 2 | `Secret` + `SecretStore`: Zugangsdaten AES-256-GCM-verschlüsselt mit Android-Keystore-Schlüssel | erledigt (JVM-Tests); Keystore-Test auf Gerät offen |
| 3 | Keep-Anmeldung (eigener Nachbau von gpsoauth), Einrichtungsbildschirm, „Verbindung testen“ zählt die Keep-Listen | gebaut, JVM-Tests grün; **K1: Test auf deinem Gerät offen** |
| – | Plan Keep-Anbindung: [docs/keep-integration-plan.md](docs/keep-integration-plan.md) | zur Abstimmung |

## Keep verbinden (K1)

1. Am Computer im Browser `https://accounts.google.com/EmbeddedSetup` öffnen,
   mit dem Google-Konto anmelden und zustimmen. Lädt die Seite danach endlos,
   ist das egal.
2. Entwicklertools öffnen (F12) → *Anwendung* bzw. *Speicher* → *Cookies* →
   `accounts.google.com` → Wert von **`oauth_token`** kopieren. Er beginnt mit
   `oauth2_4/` und gilt nur wenige Minuten, und das nur einmal.
3. In der App E-Mail-Adresse und Token eintragen, „Verbinden“ tippen.
   Bei Erfolg zeigt die App, wie viele Keep-Listen sie sieht, und welche.

Das Token nur in der App eingeben, nirgendwo sonst (nicht im Chat, nicht in
Issues). Geht es schief, steht die Fehlerklasse in der App
(z. B. `BadAuthentication`). Die genügt mir zur Diagnose.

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
./gradlew assembleRelease    # minifiziert (R8), noch unsigniert
./gradlew testDebugUnitTest  # Unit-Tests auf der JVM
./gradlew connectedDebugAndroidTest  # Tests gegen den echten Keystore, Handy per USB nötig
```

Der Gradle-Konfigurations-Cache ist abgeschaltet, weil der Release-Build sonst
am Compose-Compiler-Plugin 2.5.0 scheitert (siehe `gradle.properties`).

## Arbeitsweise

- Entwickelt wird auf Feature-Branches (`feature/…`), nie direkt auf `main`.
- **Zugangsdaten gehören nie ins Repo oder ins Log.** Der Google-Master-Token
  gewährt vollen Kontozugriff. Er wird nur mit einem Android-Keystore-Schlüssel
  verschlüsselt auf dem Gerät gespeichert und ist von Backups und
  Geräteübertragung ausgeschlossen (`res/xml/data_extraction_rules.xml`).

## Hinweis

Sowohl die Keep- als auch die Bring!-Anbindung nutzen **inoffizielle** APIs.
Sie können jederzeit ohne Vorwarnung brechen. Die App ist deshalb so gebaut,
dass ein Fehler sichtbar wird und kein Eintrag verloren geht.
