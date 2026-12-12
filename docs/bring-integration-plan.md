# Plan: Anbindung Bring!

Status: **Schritt B umgesetzt (Anmeldung, Liste wählen, Testartikel hinzufügen), Test auf dem Gerät offen.**
Grundlage: Quellcode von [bring-api](https://github.com/miaucl/bring-api) 1.1.2
(MIT-lizenziert, Basis der Bring!-Integration von Home Assistant). Gelesen im
Dezember 2026.

## 1. Was die App von Bring! braucht

1. Anmelden (E-Mail + Passwort → Access- und Refresh-Token)
2. Listen anzeigen, damit du die Zielliste auswählen kannst
3. Einträge der Zielliste lesen (zur Kontrolle, dass ein Artikel angekommen ist)
4. Artikel hinzufügen

Löschen, Abhaken, Benachrichtigungen, Rezepte und Vorlagen lassen wir weg.

## 2. Anmeldung

Bring! hat keine Anmeldeseite, die sich wie bei Google oder Amazon einbetten
ließe. Die App fragt deshalb einmal **E-Mail und Passwort** ab und schickt sie
direkt an Bring!:

| Aufruf | Inhalt |
|---|---|
| `POST https://api.getbring.com/rest/v2/bringauth` | Formular `email`, `password` → `uuid`, `publicUuid`, `bringListUUID` (Standardliste), `access_token`, `refresh_token`, `token_type`, `expires_in` |
| `POST …/v2/bringauth/token` | Formular `grant_type=refresh_token`, `refresh_token` → neuer `access_token` (+ `refresh_token`) |

Jeder Aufruf trägt die Header der Android-App: `X-BRING-API-KEY` (öffentlicher,
in der App fest eingebauter Schlüssel), `X-BRING-CLIENT: android`,
`X-BRING-APPLICATION: bring`, `X-BRING-COUNTRY`, nach der Anmeldung
`X-BRING-USER-UUID`, `X-BRING-PUBLIC-USER-UUID` und `Authorization: Bearer …`.

**Das Passwort wird nicht gespeichert.** Es lebt nur für den einen Aufruf als
`Secret` im Speicher. Gespeichert (Keystore-verschlüsselt) werden der
Refresh-Token, der Access-Token mit Ablaufzeit und die Konto-IDs. Lehnt Bring!
den Refresh-Token irgendwann ab, fragt die App erneut nach dem Passwort.

> Offen bis zum Alltagstest: wie lange Bring! einen Refresh-Token gelten lässt.
> Läuft er zu oft ab, wäre die Alternative, das Passwort Keystore-verschlüsselt
> zu speichern (wie Home Assistant es tut). Das entscheiden wir erst dann.

Wer sich bei Bring! nur mit Google oder Apple anmeldet, hat kein Passwort. In
der Bring!-App lässt sich eines setzen („Passwort vergessen“ mit derselben
E-Mail-Adresse).

## 3. Listen-Schnittstelle

| Zweck | Aufruf |
|---|---|
| Listen | `GET …/bringusers/{uuid}/lists` → `lists[]` (`listUuid`, `name`, `theme`) |
| Einträge | `GET …/v2/bringlists/{listUuid}` → `items.purchase[]` und `items.recently[]` (`uuid`, `itemId`, `specification`) |
| Hinzufügen | `PUT …/v2/bringlists/{listUuid}/items` mit `{"changes":[{"itemId","spec","uuid","operation":"TO_PURCHASE", …}],"sender":""}` |
| Sprache der Listen | `GET …/bringusersettings/{uuid}` (`userlistsettings[].usersettings[]`, Schlüssel `listArticleLanguage`) und `GET …/v2/bringusers/{uuid}` (`userLocale`) |

**Idempotenz:** Jeder Artikel bekommt beim Hinzufügen eine von der App erzeugte
`uuid`. Beim Abgleich (Schritt S) wird diese UUID **vor** dem Senden im Journal
gespeichert. Wiederholt die App nach einem Absturz denselben Aufruf, trifft er
denselben Eintrag in Bring! statt einen zweiten anzulegen.

## 4. Artikelkatalog und Sprache

Bring! speichert Katalogartikel unter einem Schweizerdeutschen Schlüssel
(`Rahm`, `Poulet`, `Rüebli`) und zeigt sie in der Sprache der Liste an (de-DE:
„Sahne“, „Hähnchen“, „Karotten“). Nur ein Katalogartikel bekommt Bild und
Kategorie, alles andere landet als freier Eintrag unter „Eigene Artikel“.

Die App lädt deshalb das Wörterbuch der Listensprache
(`https://web.getbring.com/locale/articles.<locale>.json`, wie bring-api),
speichert es lokal und erneuert es nach 30 Tagen. Ist es nicht erreichbar, geht
der Text unverändert an Bring!. Es fehlt dann nur das Bild, verloren geht nichts.

Zuordnung Text → Bring!-Artikel (`BringItemMapper`), bewusst vorsichtig:

1. Der ganze Text ist ein Katalogartikel (Groß-/Kleinschreibung egal):
   `"sahne"` → `Rahm`.
2. Der Text ist Menge + Katalogartikel oder Katalogartikel + Zusatz:
   `"2 Liter Milch"` → `Milch` mit Spezifikation `2 Liter`;
   `"Milch, laktosefrei"` → `Milch` / `laktosefrei`.
3. Sonst geht der ganze Text als freier Artikel an Bring!, ohne Aufteilung.

Mengen und Notizen von Alexa (`quantity`, `note`) werden zur Spezifikation.
Wie Gemini Einträge wirklich formuliert, zeigt K2. Danach passen wir die Regeln
an. Mit dem Testfeld in der App lässt sich die Zuordnung vorher ausprobieren.

## 5. Fehler

| Fehler | Reaktion |
|---|---|
| Falsches Passwort (401 bei der Anmeldung) / ungültige E-Mail (400) | Meldung, nichts gespeichert |
| Access-Token abgelaufen (401) | einmal per Refresh-Token erneuern, wiederholen |
| Refresh-Token ungültig | Bring! stoppt, Hinweis „Bring!-Anmeldung erneuern“. Keep und Alexa werden dann auch nicht geleert, denn ohne Bring! wird nichts gelöscht. |
| 429 / 5xx | Fehlerklasse anzeigen, nächster Lauf |
| Antwort sieht anders aus | stoppen, nichts löschen, Fehlerklasse anzeigen |
| Zielliste fehlt | Hinweis „Liste neu auswählen“ |

## 6. Bausteine

```
bring/
├── auth/BringAuthClient.kt      bringauth, bringauth/token
├── auth/BringAccountStore.kt    Konto-IDs, Refresh- und Access-Token (SecretStore)
├── auth/BringTokenProvider.kt   Access-Token-Cache + Refresh
├── api/BringApi.kt              Listen, Einträge, hinzufügen, Einstellungen
├── BringCatalog.kt              Wörterbuch der Listensprache, lokal zwischengespeichert
├── BringItemMapper.kt           Text → Artikel + Spezifikation
├── BringTarget.kt               lokaler Stand: Listen, Zielliste, deren Einträge
└── BringSetup.kt                Anmelden, Aktualisieren, Testartikel, Abmelden
```

## 7. Test B auf deinem Gerät

1. Unter **Bring!** E-Mail und Passwort eingeben, „Anmelden“.
2. Die Zielliste wählen. Für den Test am besten eine eigene, neue Liste in
   Bring! anlegen (z. B. „Test“).
3. Unter „Testartikel“ etwas eingeben, z. B. `2 Liter Milch` oder `sahne`. Die
   App zeigt, wie sie es zuordnet, fügt es hinzu und liest die Liste danach neu.
   In der Bring!-App sollte der Artikel mit Bild erscheinen.

Danach folgt Schritt S: der Abgleich mit Journal für Keep und Alexa, zunächst
ohne Löschen.
