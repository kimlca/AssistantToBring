# Plan: Anbindung Google Keep

Status: **abgestimmt; Abschnitte 1–3 umgesetzt (Anmeldung, Lesen der Listen), Rest folgt.**
Grundlage: Quellcode von [gkeepapi](https://github.com/kiwiz/gkeepapi),
[gpsoauth](https://github.com/simon-weber/gpsoauth) (Python) und
[gpsoauth-java](https://github.com/rukins/gpsoauth-java), alle MIT-lizenziert.
Gelesen im Dezember 2026.

## 1. Was die App von Keep braucht

Nur vier Operationen, mehr nicht:

1. Anmelden (Master-Token → Access-Token)
2. Alle Listen anzeigen, damit du die Posteingangs-Liste auswählen kannst
3. Nicht abgehakte Einträge dieser Liste lesen
4. Einzelne Einträge löschen

Notizen, Labels, Erinnerungen, Medien und Freigaben aus gkeepapi lassen wir
weg. Der Kotlin-Nachbau wird dadurch klein, und es gibt weniger Stellen, die
brechen können.

## 2. Authentifizierung

### Token-Kette

| Token | Präfix | Gültigkeit | Woher | Wird gespeichert? |
|---|---|---|---|---|
| OAuth-Token (Cookie) | `oauth2_4/` | Minuten, **einmalig** verwendbar | Cookie `oauth_token` nach Login auf `accounts.google.com/EmbeddedSetup` | **Nein**, wird sofort umgetauscht |
| Master-Token | `aas_et/` | läuft nicht ab (bis Widerruf) | Tausch gegen OAuth-Token (`service=ac2dm`, `ACCESS_TOKEN=1`) | **Ja**, Keystore-verschlüsselt |
| Access-Token | `ya29.` | ca. 1 h | `perform_oauth` mit Master-Token, `app=com.google.android.keep`, `client_sig=38918a453d07199354f8b19af05ec6562ced5788`, Scopes `memento` + `reminders` | Ja, verschlüsselt mit Ablaufzeit, damit nicht jeder 15-Minuten-Lauf neu authentifiziert |

Alle Auth-Aufrufe gehen als `POST https://android.clients.google.com/auth` mit
formularkodiertem Body (`application/x-www-form-urlencoded`) und
`User-Agent: GoogleAuth/1.4`. Die Antwort ist Text mit `Schlüssel=Wert`-Zeilen.

Zusätzlich braucht es eine **Android-ID** (16 Hex-Zeichen). Die App erzeugt sie
einmal zufällig und verwendet sie danach immer wieder.

### Einrichtung in der App

Eingabefeld für E-Mail und Token. Die App erkennt das Token am Präfix:
- `oauth2_4/…` → sofort gegen den Master-Token tauschen, dann verwerfen.
- `aas_et/…` → direkt als Master-Token übernehmen (falls du schon einen hast).

Danach folgt sofort ein Probelauf („Verbindung testen“), der die Keep-Listen
lädt. Erst wenn er klappt, wird gespeichert.

**Umgesetzt (Hauptweg, weil kein PC vorhanden):** Login in einem WebView in
der App (`GoogleLoginScreen`), der `oauth_token`-Cookie wird über den
`CookieManager` ausgelesen (wie bei Aurora Store), die E-Mail-Adresse per
JavaScript aus der Seite (`#profileIdentifier`). Nur Google-Hosts bleiben im
WebView, kein JS-Bridge, Cookies und Speicher werden vor und nach dem Login
gelöscht. Ob Google den Login im WebView zulässt, zeigt K1.

### Entscheidung: gpsoauth-java als Abhängigkeit oder eigener Port?

**Empfehlung: Die rund 150 Zeilen Protokoll-Logik selbst in Kotlin nachbauen,
mit gpsoauth (Python) und gpsoauth-java als Vorlage, statt gpsoauth-java
einzubinden.** Gründe aus dem Quellcode von gpsoauth-java 1.1.1:

1. **Absturz auf Android 10–12:** `Utils.getMapFromString` nutzt
   `String.lines()` (erst ab API 33), `AuthClient` nutzt `Map.of()` (ab API 30).
   Bei minSdk 29 wirft das `NoSuchMethodError`.
2. **Tokens in der URL:** Alle Parameter, also auch der Master-Token, landen in
   der Query-URL statt im POST-Body. URLs tauchen eher in Logs und
   Fehlermeldungen auf. Kodiert werden außerdem nur Leerzeichen, ein `+` oder
   `/` im Token geht also unkodiert durch.
3. **Antwort-Parsing schneidet ab:** `split("=")` und dann `a[1]`, ein Wert mit
   `=` wird also abgeschnitten.
4. **Reflection:** Parameter werden per Reflection über Getter eingesammelt, die
   Antwort über Gson geparst. Unter R8 braucht das Keep-Regeln, sonst bricht es
   im Release-Build stillschweigend.
5. Netzwerkfehler kommen als `RuntimeException` statt als behandelbarer Typ.

Der Eigenbau ist klein (drei Requests, ein Text-Parser), lässt sich gut testen
und bringt keine weiteren Abhängigkeiten mit. Die Lizenz (MIT) erlaubt es; die
Herkunft vermerken wir im Code.

> **Entschieden (12.12.2026): Nachbau.** Umgesetzt in `keep/auth/`.

**TLS in der Umsetzung:** Der Auth-Host läuft nicht über OkHttp, sondern über
einen eigenen, schlanken HTTP/1.1-Client auf einem `SSLSocket`
(`TlsSocketAuthTransport`). OkHttp bietet immer ALPN an, und genau das quittiert
Google laut gpsoauth mit `BadAuthentication`. Der eigene Socket bietet kein ALPN
an, schaltet TLS-Session-Tickets ein (auch das verlangt Google), setzt SNI
ausdrücklich und behält die Standard-Cipher-Liste des Geräts. Die Keep-API selbst
(`www.googleapis.com`) läuft normal über OkHttp.

### TLS-Eigenheit

gpsoauth (Python) dokumentiert, dass Google bei abweichender Cipher-Liste oder
gesetztem ALPN mit `BadAuthentication` (HTTP 403) antwortet. Auf einem echten
Android-Gerät läuft TLS über Conscrypt/BoringSSL, also denselben Stack, den
Google Play Services selbst verwenden. Das sollte passen, ist aber der
wahrscheinlichste Grund für einen Fehlschlag. Deshalb ist Phase K1 ein Test auf
deinem Gerät. Für den Auth-Host bekommt der Client nur HTTP/1.1. Falls das nicht
reicht, ist der nächste Hebel die ConnectionSpec.

## 3. Keep-Protokoll

Ein einziger Endpunkt für Lesen und Schreiben:

```
POST https://www.googleapis.com/notes/v1/changes
Authorization: OAuth <access-token>
```

```jsonc
{
  "nodes": [ /* geänderte Knoten, sonst leer */ ],
  "clientTimestamp": "2026-12-12T10:00:00.000000Z",
  "targetVersion": "<toVersion des letzten Laufs>",   // fehlt beim ersten Lauf
  "requestHeader": {
    "clientSessionId": "s--<ms>--<10 Ziffern>",
    "clientPlatform": "ANDROID",
    "clientVersion": { "major": "9", "minor": "9", "build": "9", "revision": "9" },
    "capabilities": [ {"type":"NC"}, {"type":"PI"}, {"type":"LB"}, {"type":"AN"},
                      {"type":"SH"}, {"type":"DR"}, {"type":"TR"}, {"type":"IN"},
                      {"type":"SNB"}, {"type":"MI"}, {"type":"CO"} ]
  }
}
```

Antwort: `nodes[]`, `toVersion`, `truncated` (dann weiterblättern),
`forceFullResync` (lokalen Stand verwerfen und neu laden), `upgradeRecommended`.

Relevante Knotentypen (`kind: "notes#node"`):

| `type` | Bedeutung | Wichtige Felder |
|---|---|---|
| `LIST` | Liste | `id`, `serverId`, `title`, `isArchived`, `timestamps.trashed/deleted` |
| `LIST_ITEM` | Eintrag | `id`, `serverId`, `parentId` (= Liste), `parentServerId`, `text`, `checked`, `sortValue`, `baseVersion`, `superListItemId` (Einrückung) |

Ein **gelöschter Knoten** kommt in einer Änderungsantwort ohne `parentId` zurück.

**Löschen eines Eintrags** (wie gkeepapi `ListItem.delete()`): Den Knoten mit
gesetztem `timestamps.deleted = jetzt` (und `timestamps.updated`) in `nodes`
mitschicken. Dafür speichern wir das **rohe JSON** jedes relevanten Knotens und
ändern beim Zurückschicken nur diese Zeitstempel. Felder, die wir nicht
modellieren, gehen so nicht verloren.

Zeitformat: `yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'` (UTC).

## 4. Lokaler Zustand

Klein, als JSON in DataStore (kotlinx.serialization), Keystore-verschlüsselt
nur für Geheimnisse:

- `keepVersion`: `toVersion` des letzten erfolgreichen Abgleichs
- Listen-Übersicht (id, Titel) für die Auswahl
- Rohe Knoten **nur der gewählten Liste** (dazu die Liste selbst)
- **Übertragungsjournal** pro Keep-Eintrag (siehe unten)

Der erste Lauf ohne `targetVersion` lädt alle Notizen einmal komplett. Danach
kommen nur noch die Änderungen, also wenige Kilobyte alle 15 Minuten.

## 5. Ablauf eines Sync-Laufs mit Schutz vor Datenverlust

```
1. changes(targetVersion) bis truncated=false → lokalen Zustand mergen
2. Kandidaten = Einträge der gewählten Liste:
      nicht gelöscht, nicht im Papierkorb, checked=false, Text nicht leer (getrimmt)
3. Für jeden Kandidaten mit Journal-Status ≠ IN_BRING:
      Bring!: Artikel hinzufügen
      → erst bei bestätigter Antwort (2xx) Journal = IN_BRING (persistiert!)
4. Für jeden Journal-Eintrag IN_BRING:
      Keep: Eintrag löschen (ein Batch-Request)
      → bei bestätigter Antwort Journal-Eintrag entfernen
5. keepVersion speichern, Status/Log schreiben
```

Eigenschaften:

- **Kein Verlust:** Ein Eintrag verschwindet aus Keep nur, wenn Bring! ihn
  vorher bestätigt hat. Schlägt Bring! fehl, bleibt er in Keep und wird beim
  nächsten Lauf erneut versucht.
- **Keine Dubletten nach Absturz:** Stirbt die App zwischen Schritt 3 und 4,
  steht im Journal `IN_BRING`. Der nächste Lauf löscht dann nur noch in Keep,
  ohne erneut in Bring! hinzuzufügen. (Zusätzlich ist Bring! gutmütig: Ein
  Artikel, der schon auf der Liste steht, wird nicht doppelt angelegt.)
- **Geänderter Text:** Hat jemand den Eintrag zwischen Schritt 3 und 4 in Keep
  bearbeitet (`baseVersion`/Text weicht vom Journal ab), wird nicht gelöscht.
  Der neue Text gilt als neuer Kandidat.
- **Abgehakte Einträge** bleiben unangetastet in Keep.
- **Nie parallel:** Periodischer Lauf und „Jetzt abgleichen“ laufen als
  `uniqueWork`, zusätzlich hinter einem Mutex.

## 6. Fehler sichtbar machen

| Fehler | Erkennung | Reaktion |
|---|---|---|
| Kein Netz / Timeout | `IOException` | WorkManager-Retry mit Backoff, Status „wartet auf Netz“ |
| Access-Token abgelaufen | HTTP 401 | einmal neu holen, Request wiederholen |
| Master-Token ungültig/widerrufen | `Error=BadAuthentication` u. ä. | Sync stoppen, Benachrichtigung „Google-Anmeldung erneuern“ |
| Rate-Limit | HTTP 429 | exponentieller Backoff (wie gkeepapi) |
| API geändert | unbekannte Felder egal; fehlende Pflichtfelder, `upgradeRecommended`, unerwartete Statuscodes | Sync stoppen (nichts löschen!), Benachrichtigung mit Fehlerklasse |
| `forceFullResync` | Flag in Antwort | lokalen Keep-Zustand verwerfen, Journal **behalten**, voll neu laden |
| Liste nicht mehr vorhanden | gewählte ID fehlt | Sync stoppen, Hinweis „Liste neu auswählen“ |

Jeder Lauf schreibt einen Eintrag ins sichtbare Sync-Log: Zeit, Anzahl
übertragen / gelöscht, Fehlerklasse und eine knappe Meldung. Tokens, Passwörter
oder rohe Antworten der Auth-Endpunkte stehen dort nie.

## 7. Umgang mit dem Master-Token

- Typ `Secret` als Value Class mit `toString() = "Secret(***)"`, damit er nicht
  versehentlich in Strings, Logs oder Exceptions landet. Ein Unit-Test sichert
  das ab.
- Verschlüsselung mit AES-256-GCM und einem Schlüssel im Android Keystore
  (nicht exportierbar). Abgelegt wird nur der Geheimtext. Das veraltete
  `security-crypto`/`EncryptedSharedPreferences` nutzen wir nicht.
- Kein HTTP-Logging-Interceptor für den Auth-Host, auch nicht im Debug-Build.
  Für andere Hosts nur im Debug-Build und mit geschwärztem `Authorization`.
- R8 entfernt in Release-Builds `Log.d`/`Log.v`
  (`-assumenosideeffects`).
- Backups und Geräteübertragung sind ausgeschlossen (schon umgesetzt).
- Die Tokens gibst du nur in der App ein, **niemals hier im Chat oder in
  Issues**. Ich teste deshalb gegen aufgezeichnete Antworten, nicht gegen dein
  Konto.

## 8. Bausteine

```
io.github.kimlca.assistanttobring
├── core/Secret.kt, core/SecretStore.kt      Keystore-Verschlüsselung
├── keep/auth/GoogleAuthClient.kt            exchange_token, perform_oauth (Port gpsoauth)
├── keep/auth/KeepTokenProvider.kt           Access-Token-Cache + Refresh
├── keep/api/KeepApi.kt                      POST notes/v1/changes
├── keep/api/KeepModels.kt                   rohe Knoten (JsonObject) + typisierte Sicht
└── keep/KeepInbox.kt                        lists(), pendingItems(list), delete(items)
```

Bibliotheken (neu): OkHttp 5.5, kotlinx-serialization-json 1.13,
kotlinx-coroutines 1.11, DataStore 1.3, WorkManager 2.12, für Tests
OkHttp-MockWebServer und JUnit.

## 9. Tests

- **Unit-Tests (JVM):** Parser der Auth-Antwort; Formularkodierung (`+`, `/`,
  `=` in Tokens); Zeitstempel-Format; Merge-Logik (neu, geändert, gelöscht,
  `truncated`, `forceFullResync`); Kandidatenauswahl; Journal-Zustandsmaschine
  inklusive „Absturz zwischen Bring! und Keep“; `Secret.toString()`.
- **MockWebServer:** komplette Läufe gegen aufgezeichnete, anonymisierte
  Antworten (Fixtures nach dem Muster der gkeepapi-Testdaten).
- **Auf deinem Gerät:** „Verbindung testen“ und das Sync-Log. Ich habe keinen
  Zugang zu deinem Konto und soll ihn auch nicht haben.

## 10. Umsetzung in Feature-Branches

| Branch | Inhalt | Prüfbar durch |
|---|---|---|
| `feature/secret-store` | `Secret`, Keystore-Verschlüsselung, Tests | Unit-Tests |
| `feature/keep-auth` | Auth-Port, Einrichtungsbildschirm, „Verbindung testen“ (zeigt Anzahl Listen) | **K1: dein Gerät**. Hier zeigt sich das TLS-/BadAuthentication-Risiko |
| `feature/keep-read` | `changes`, Merge, Listenauswahl, Vorschau der offenen Einträge | K2: dein Gerät, nur lesend |
| `feature/keep-delete` | Löschen + Journal (noch ohne Bring!, z. B. Testschalter „nur löschen“ für eine Testliste) | K3: dein Gerät mit Testliste |

Danach folgen die Bring!-Anbindung und der WorkManager-Sync. Erst dann wird
etwas automatisch gelöscht.

## 11. Risiken und offene Punkte

- **Inoffizielle API:** Google kann `notes/v1` oder den Auth-Ablauf jederzeit
  ändern. Deshalb gilt im Zweifel: anhalten statt löschen.
- **Kontorisiko:** Die App gibt sich gegenüber Google als Keep-App aus. gkeepapi
  macht das seit Jahren und wird breit genutzt, Sperren sind nicht bekannt.
  Ausschließen lässt sich das Risiko aber nicht.
- **Gemini-Format:** Wie Gemini Einträge genau anlegt (eine Zeile pro Artikel?
  Mengen wie „2 Liter Milch“ im Text?), prüfen wir in K2 an echten Daten. Die
  Zuordnung Text → Bring!-Artikel/Spezifikation gehört zur Bring!-Anbindung.
