# Changelog

All notable changes. The section of a version becomes its release notes.

## [Unreleased]

### Fixed
- After a failed automatic run (e.g. no connection), the next automatic run is logged even if it had nothing to do, so "Last run" no longer keeps showing the old failure while everything works again.
- Diagnostic report: "automatic=on" without "since never" when the switch was turned on before 0.5.0.

## [0.5.0]

Fifth test version for the device: background settings against battery saving, a sign of life and warnings when the transfer stalls or items hang, and a diagnostic report. The first version that can be installed with the in-app update.

### Added
- Background settings (as in GalaxyTimerSync): *Settings → Background* shows whether the battery use is unrestricted and whether Android may pause the app when unused, with buttons that open the matching Android settings, and a hint for Samsung's "Never sleeping apps" list. The overview shows a notice while either is not set.
- Sign of life: with the automatic transfer on, the overview shows the time of the last automatic run, also of runs that had nothing to do. If no automatic run came for 4 hours, the card says so and a notification appears (checked by the background checks, repeated daily).
- Stuck items: an item that Bring! has not confirmed, or that was not checked off or deleted, for more than a day is shown on the transfer card and reported with a notification. It stays open in the source and is tried again.
- Diagnostic report: *Settings → About → Copy diagnostic report* copies a short text with versions, background settings, connection states and the last runs, for a problem report. It contains no passwords, tokens, e-mail addresses, list names or items.

### Changed
- An automatic run with nothing new, nothing pending and nothing to check off no longer contacts Bring! and is not added to the run log, so the log keeps the runs that did something.
- GitHub Actions are pinned to commit hashes; Dependabot suggests library and action updates.

## [0.4.0]

Fourth test version for the device: check off or delete in Keep and Alexa, automatic transfer, in-app updates and a new layout.

### Added
- Check off or delete in Keep and Alexa (K3 / A3): once Bring! has confirmed an item, the app checks it off (default) or deletes it in its source, as chosen in the settings. Only items unchanged since they were sent; Keep is read again right before, Alexa refuses an edited item by its version. An article Bring! already has with another note stays open in the source.
- Automatic transfer every 15 minutes (W), switched on in the settings; runs in the background while the phone is online.
- In-app updates: *Settings → Updates* finds new versions on the GitHub releases page (once a day in the background, with a notification), downloads the APK, checks size, SHA-256 and signing key, and hands it to Android's installer. Test versions (prereleases) can be included or not. Works once the repository is public.
- License: GNU General Public License v3.0 or later; notices of the MIT-licensed projects the protocol code follows are in `THIRD_PARTY_NOTICES.md`. The settings page has an "About" card.

### Changed
- New layout with three pages: **Overview** (transfer, one status line per connection, banners for missing notification permission and new versions), **Connections** (Google Keep, Alexa and Bring! one at a time) and **Settings** (transfer options, connection alerts, updates, about).
- The Keep and Alexa previews no longer say that nothing is transferred.
- README rewritten for a public repository.

## [0.3.0]

Third test version for the device: notifications when a connection stops working. Nothing is deleted in Keep or Alexa yet.

### Added
- Connection alerts: every 6 hours (when online) the app checks Google Keep, Alexa and Bring! in the background and shows an Android notification when a connection stops working. A sign-in that is no longer accepted is reported at once, other problems only if they are still there at the next check; the notification repeats daily until the connection works again. The new card "Connection alerts" asks for the notification permission and offers "Check now" and "Test notification".

### Fixed
- Alexa: the built-in shopping list (type `SHOP` on amazon.de) is shown as "Shopping list" and sorted first.

## [0.2.0]

Second test version for the device: the transfer to Bring!. Nothing is deleted in Keep or Alexa yet.

### Added
- Transfer to Bring! (S): "Transfer now" copies new items from the Keep inbox list and the Alexa list to the chosen Bring! list. A journal remembers every item, so nothing is sent twice, also after a crash or a failed connection; the Bring! list is read back to confirm. Articles already on the Bring! list are not added again. Nothing is deleted in Keep or Alexa yet.

### Fixed
- Alexa list chooser: a built-in list of an unknown type shows its type instead of "(untitled)".

## [0.1.0]

First test version for the device. Nothing is moved or deleted yet: the app signs in to Google Keep, Amazon Alexa and Bring!, shows previews and can add a test item to Bring!.

### Added
- Connect Google Keep: sign-in entirely inside the app (K1), local copy of the lists and preview of the inbox list (K2).
- Connect Amazon Alexa: sign-in inside the app, read the shopping list (A1).
- Connect Bring!: sign-in with e-mail and password (the password is not stored), choose the target list, add a test item. Item texts are matched against Bring!'s article catalog in the list's language, quantities such as "2 Liter" become the specification (B).
- Credentials encrypted with an Android Keystore key, excluded from backups and device transfer.
- Signed releases via GitHub Actions with a fixed key, so updates install over the existing app.
- English user interface, German when the phone is set to German.
