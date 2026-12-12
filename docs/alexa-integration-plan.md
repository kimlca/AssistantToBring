# Plan: Alexa-Einkaufsliste als zweite Quelle

Status: **abgestimmt (Alexa vor Bring!); A1 umgesetzt (Anmeldung, Listen lesen), Test auf dem Gerät offen.**
Grundlage: Quellcode von [alexa-remote](https://github.com/Apollon77/alexa-remote)
8.2.0 (12.12.2026) und [alexa-cookie2](https://github.com/Apollon77/alexa-cookie)
(beide MIT-lizenziert, Basis der Alexa-Anbindung von ioBroker und Home
Assistant). Gelesen im Dezember 2026.

```
Gemini ──► Google Keep ─┐
                        ├──► AssistantToBring ──► Bring!
Alexa  ──► Alexa-Liste ─┘        │
            ▲                    │
            └── Eintrag löschen ◄┘  (erst nach Bestätigung durch Bring!)
```

## 1. Warum nicht offiziell

Amazon hat die offizielle Listen-Schnittstelle für Drittanbieter-Skills im
Juli 2024 abgeschaltet (damals endeten z. B. die Todoist- und Any.do-Anbindung).
Übrig bleibt die Schnittstelle, die die Alexa-App selbst nutzt. alexa-remote
verwendet sie und ist im Frühjahr 2026 auf Amazons neue Listen-API „v2“
umgestiegen.

## 2. Was die App von Alexa braucht

1. Anmelden (Amazon-Login → Refresh-Token → Cookies)
2. Listen anzeigen (Auswahl, Standard ist die Alexa-„Einkaufsliste“)
3. Aktive Einträge einer Liste lesen
4. Einzelne Einträge löschen

## 3. Anmeldung, komplett auf dem Handy

Wie bei Keep über Amazons eigene Anmeldeseite in der App. Passwort,
Zwei-Faktor-Code und eventuelle Captchas laufen auf Amazons Seite. Die App sieht
nur das Ergebnis.

| Schritt | Was passiert |
|---|---|
| a | App erzeugt einmalig eine Geräte-ID und einen PKCE-Schlüssel und öffnet im WebView `https://www.amazon.de/ap/signin?…` mit den OpenID/OAuth-Parametern der Alexa-App (`openid.oa2.client_id=device:<ID>`, `scope=device_auth_access`, `code_challenge_method=S256`, Rücksprung `/ap/maplanding`). Vorher setzt sie die Cookies `frc` und `map-md`, wie alexa-cookie es tut. |
| b | Du meldest dich an. Amazon leitet auf `/ap/maplanding?openid.oa2.authorization_code=…` um. Die App fängt diese Adresse ab (sie wird nicht geladen) und schließt die Seite. |
| c | `POST https://api.amazon.de/auth/register` mit Code und PKCE-Verifier registriert die App als „Gerät“. Antwort: **Refresh-Token** (dauerhaft), Access-Token, Cookies. |
| d | `POST https://www.amazon.de/ap/exchangetoken/cookies` tauscht den Refresh-Token jederzeit gegen frische Sitzungs-Cookies. Danach holt ein Aufruf auf `alexa.amazon.de` das `csrf`-Cookie. |

Der **Refresh-Token** entspricht dem Google-Master-Token. Er gewährt weitreichenden
Zugriff auf das Amazon-Konto und wird genauso behandelt: `Secret`, nur
Keystore-verschlüsselt, nie im Log. Die App erscheint in deinem Amazon-Konto
unter *Geräte* als „AssistantToBring“. Dort kannst du sie jederzeit abmelden, damit
wird der Token ungültig.

## 4. Listen-Schnittstelle

Alle Aufrufe gehen an `https://www.amazon.de/alexashoppinglists/api/v2/…` mit
den Sitzungs-Cookies, dem Header `csrf`, `Referer`/`Origin` auf
`alexa.amazon.de` und dem User-Agent der Alexa-App, wie bei alexa-remote.

| Zweck | Aufruf |
|---|---|
| Listen | `POST …/lists/fetch` mit `{"listAttributesToAggregate":[{"type":"totalActiveItemsCount"}],"listOwnershipType":null}` → `listInfoList[]` (`listId`, `listName`, `listType`) |
| Einträge | `POST …/lists/{listId}/items/fetch?limit=100` mit `{"itemAttributesToProject":["quantity","note"]}` → `itemInfoList[]` (`itemId`, `itemName`, `itemStatus` ACTIVE/COMPLETE, `version`, `quantity`, `note`) |
| Löschen | `DELETE …/lists/{listId}/items/{itemId}?version={version}` |

Das Löschen verlangt die **Version** des Eintrags. Das ist eine eingebaute
Sicherung: Wurde der Eintrag inzwischen geändert, lehnt Amazon das Löschen ab,
und wir behandeln ihn als neuen Kandidaten.

Offen bis zum Test A1: ob es bei mehr als 100 Einträgen eine Folgeseite gibt.
Bis das geklärt ist, hält die App bei genau 100 Einträgen an und meldet das, statt
etwas zu übersehen.

## 5. Abgleich: dieselben Regeln wie für Keep

- Kandidat: `itemStatus = ACTIVE`, Name nicht leer. Erledigte Einträge bleiben
  in der Alexa-Liste.
- Übertragungsjournal pro Eintrag, Schlüssel `(Quelle, Eintrags-ID)`: erst
  Bring! bestätigt, dann wird in Alexa gelöscht. Bei einem Absturz dazwischen
  wird nur noch gelöscht, nicht doppelt übertragen.
- Mengen: `quantity` bzw. `note` von Alexa gehen später in die
  Bring!-Spezifikation (z. B. „2 Liter“).

## 6. Fehler

| Fehler | Reaktion |
|---|---|
| Cookies abgelaufen (401/403) | einmal per Refresh-Token neu holen, wiederholen |
| Refresh-Token ungültig (Gerät in Amazon abgemeldet) | Alexa-Abgleich stoppen, Hinweis „Amazon-Anmeldung erneuern“. **Keep läuft weiter.** |
| Rate-Limit (429, `retryAfter`) | warten, nächster Lauf |
| Antwort sieht anders aus | Alexa-Abgleich stoppen, nichts löschen, Fehlerklasse anzeigen |

Die Quellen sind unabhängig: Fällt Alexa aus, läuft Keep weiter, und umgekehrt.

## 7. Umbau der App

Keep wird zu einer von zwei **Quellen** hinter einer gemeinsamen Schnittstelle:

```
Source
├── KeepSource   (vorhanden: Anmeldung, Lesen; Löschen folgt)
└── AlexaSource  (neu)
     ├── alexa/auth/AmazonLogin.kt        WebView-Login, PKCE, Geräteregistrierung
     ├── alexa/auth/AmazonCookies.kt      Refresh-Token → Cookies + csrf
     └── alexa/api/AlexaListsApi.kt       lists/fetch, items/fetch, delete
```

Startbildschirm: eine Karte pro Quelle (an/aus, Anmeldung, Liste, Vorschau),
darunter Bring!.

## 8. Reihenfolge

| Schritt | Inhalt | Prüfbar durch |
|---|---|---|
| **A1** | Amazon-Login in der App, Listen wählen, Vorschau der aktiven Einträge (nur lesen) | dein Gerät. Hier zeigt sich, ob Amazon den Login und die Registrierung akzeptiert |
| B | Bring!-Anbindung (Anmeldung, Liste wählen, Artikel hinzufügen), [Plan](bring-integration-plan.md), umgesetzt | dein Gerät mit einer Test-Liste in Bring! |
| S | Abgleich mit Journal für beide Quellen, noch ohne Löschen | dein Gerät |
| K3 / A3 | Löschen in Keep bzw. Alexa nach Bestätigung durch Bring! | Test-Listen |
| W | Automatischer Lauf alle 15 Minuten (WorkManager) | Alltag |

## 9. Risiken

- **Inoffizielle API:** Amazon hat die Listen-Schnittstelle 2024 und 2026
  umgebaut. Das kann wieder passieren. Dann stoppt nur der Alexa-Teil, und es
  geht nichts verloren.
- **Kontorisiko:** Die App meldet sich wie die Alexa-App an und erscheint als
  registriertes Gerät. ioBroker und Home Assistant machen das seit Jahren in
  großer Zahl, Sperren sind nicht bekannt. Ausschließen lässt es sich nicht.
- **Domain:** Der Plan geht von `amazon.de` aus. Andere Länder ließen sich später
  einstellbar machen.
