# Changelog

All notable changes. The section of a version becomes its release notes.

## [Unreleased]

### Added
- Check off or delete in Keep and Alexa (K3 / A3): once Bring! has confirmed an item, the app checks it off (default) or deletes it in its source, as chosen on the transfer card. Only items unchanged since they were sent; Keep is read again right before, Alexa refuses an edited item by its version. An article Bring! already has with another note stays open in the source.
- Automatic transfer every 15 minutes (W), switched on on the transfer card; runs in the background while the phone is online.

### Changed
- The Keep and Alexa previews no longer say that nothing is transferred.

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
